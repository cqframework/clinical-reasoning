package org.opencds.cqf.fhir.cr.measure.common

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.jvm.JvmName
import org.hl7.elm.r1.VersionedIdentifier
import org.opencds.cqf.cql.engine.execution.CqlEngine
import org.opencds.cqf.cql.engine.execution.EvaluationResult
import org.opencds.cqf.cql.engine.execution.EvaluationResults
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage

private val logger = KotlinLogging.logger {}

/** What evaluating the CQL of a measure gave for a subject, or found out before any subject. */
internal class MeasureOutcome(
    val measure: MeasureDef,
    val subjectId: String? = null,
    val result: EvaluationResult? = null,
    /** Of the measure's observation and stratifier functions. */
    val functionResults: List<CqlEvaluationResult> = emptyList(),
    val error: EvaluationError? = null,
)

/** Evaluates all expressions of libraries for a subject such as `Patient/123`. */
fun interface SubjectEvaluator {
    fun evaluate(libraries: List<VersionedIdentifier>, subjectId: String): EvaluationResults
}

/**
 * Evaluates the CQL of a fixed set of measures on one engine, for any number of subjects.
 *
 * Work that is the same for every subject is done once and kept: checking the libraries and their
 * value sets, validating stratifier expressions, and resolving function definitions. Keep a session
 * for as long as the engine is in use rather than creating one per subject.
 *
 * Not thread-safe, like the engine it uses.
 *
 * @param plan names the measures and their libraries
 * @param engine with the subjects' data
 * @param evaluator evaluates on the engine, with the plan's parameters
 */
class MeasureSession(
    plan: CqlPlan,
    @get:JvmName("engine") val engine: CqlEngine,
    private val evaluator: SubjectEvaluator,
) {
    private val measuresByLibrary: Map<VersionedIdentifier, List<MeasureDef>> =
        plan.measures.groupBy({ it.library }, { it.definition }).mapKeys {
            VersionedIdentifier().withId(it.key)
        }

    private val preValidator = MeasureLibraryPreValidator(engine)

    /** The libraries that passed validation, which is all that a session remembers. */
    private val bound = HashMap<VersionedIdentifier, BoundLibrary>()

    /**
     * Evaluates every measure for each subject in turn.
     *
     * @param subjectIds subject references, such as `Patient/123`
     * @return the CQL results and errors for each measure
     */
    fun evaluate(subjectIds: List<String?>): CompositeEvaluationResultsPerMeasure {
        val binding = bind()
        return CompositeEvaluationResultsPerMeasure.of(
            binding.failures.asSequence() +
                subjectIds.asSequence().flatMap { evaluateSubject(it, binding.libraries) }
        )
    }

    /**
     * Evaluates every measure for each subject in turn, passing on each subject's results before
     * evaluating the next. Errors that belong to no subject come first, with a null subject.
     */
    fun evaluateEach(subjectIds: Iterable<String?>, results: SubjectResultsConsumer) {
        val binding = bind()
        if (binding.failures.isNotEmpty()) {
            results.accept(
                null,
                CompositeEvaluationResultsPerMeasure.of(binding.failures.asSequence()),
            )
        }
        subjectIds.forEachIndexed { i, subjectId ->
            if (i % SUBJECT_LOG_INTERVAL == 0) {
                logger.debug {
                    "Evaluating ${binding.libraries.size} libraries for subject ${i + 1}"
                }
            }
            val outcomes = evaluateSubject(subjectId, binding.libraries)
            results.accept(
                subjectId,
                CompositeEvaluationResultsPerMeasure.of(outcomes.asSequence()),
            )
        }
    }

    /** A library with those of its measures that can be evaluated. */
    private class BoundLibrary(
        val library: VersionedIdentifier,
        val measures: List<MeasureDef>,
        /** Null if the library can't be resolved. Evaluating it says why. */
        val functions: FunctionEvaluationHandler?,
        val failures: List<MeasureOutcome>,
    )

    private class Binding(val libraries: List<BoundLibrary>, val failures: List<MeasureOutcome>)

    /**
     * Checks what does not depend on the subject. A library or measure that cannot be used is left
     * out and has one error, which keeps the original diagnostic. A library's failure is not
     * remembered, because it may be passing, such as an unreachable terminology server.
     */
    private fun bind(): Binding {
        val failures = ArrayList<MeasureOutcome>()
        val libraries = ArrayList<BoundLibrary>()
        for ((library, measures) in measuresByLibrary) {
            val known = bound[library]
            val failure = if (known == null) preValidator.failureOf(library) else null
            if (failure != null) {
                measures.mapTo(failures) { MeasureOutcome(it, error = failure) }
            } else {
                libraries += known ?: bindMeasures(library, measures).also { bound[library] = it }
            }
        }
        return Binding(
            libraries.filter { it.measures.isNotEmpty() },
            failures + libraries.flatMap { it.failures },
        )
    }

    private fun bindMeasures(
        library: VersionedIdentifier,
        measures: List<MeasureDef>,
    ): BoundLibrary {
        val functions = FunctionEvaluationHandler(engine, library)
        if (!functions.canResolveLibrary()) {
            return BoundLibrary(library, measures, null, emptyList())
        }
        val failures = measures.mapNotNull { bindingFailure(functions, it) }
        val unusable = failures.map { it.measure }
        return BoundLibrary(library, measures.filter { it !in unusable }, functions, failures)
    }

    private fun bindingFailure(
        functions: FunctionEvaluationHandler,
        measure: MeasureDef,
    ): MeasureOutcome? =
        try {
            functions.bind(measure)
            null
        } catch (e: Exception) {
            val message = "Exception for measure: ${measure.url}, Message: ${e.message}"
            logger.error(e) { message }
            MeasureOutcome(measure, error = EvaluationError(Stage.BIND, null, message))
        }

    // All libraries are evaluated within one subject context, because the engine drops its cached
    // expression results when the subject changes.
    private fun evaluateSubject(
        subjectId: String?,
        libraries: List<BoundLibrary>,
    ): List<MeasureOutcome> {
        checkNotNull(subjectId) { "SubjectId is required in order to calculate." }
        if (libraries.isEmpty()) {
            return emptyList()
        }
        val (type, id) = typeAndId(subjectId)
        var isEnteredContext = false
        return try {
            isEnteredContext = engine.state.enterContext(type, id)
            val evaluated = evaluator.evaluate(libraries.map { it.library }, subjectId)
            libraries.flatMap { evaluateMeasures(it, subjectId, type, evaluated) }
        } catch (e: Exception) {
            // Nothing could be evaluated, so this concerns every measure
            failures(libraries.flatMap { it.measures }, subjectId, e)
        } finally {
            engine.state.exitContext(isEnteredContext)
        }
    }

    private fun evaluateMeasures(
        library: BoundLibrary,
        subjectId: String,
        subjectType: String,
        evaluated: EvaluationResults,
    ): List<MeasureOutcome> {
        val result = evaluated.getResultFor(library.library)
        val exception = evaluated.getExceptionFor(library.library)
        if (exception != null) {
            // Functions would fail on the missing expression results, which hides the underlying
            // cause
            return failures(library.measures, subjectId, exception, result)
        }
        if (result == null) {
            val missing =
                IllegalStateException(
                    "Evaluation result in versionless search not found for identifier with ID: ${library.library.id}"
                )
            return failures(library.measures, subjectId, missing)
        }

        val functions = checkNotNull(library.functions).forSubject(result, subjectType)
        return library.measures.flatMap { measure ->
            // What is wrong with one measure does not concern the others, even in the same library
            try {
                listOf(MeasureOutcome(measure, subjectId, result, functions.evaluate(measure)))
            } catch (e: Exception) {
                failures(listOf(measure), subjectId, e)
            }
        }
    }

    /** @param result what could be evaluated in spite of the exception */
    private fun failures(
        measures: List<MeasureDef>,
        subjectId: String,
        exception: Exception,
        result: EvaluationResult? = null,
    ): List<MeasureOutcome> {
        val error = EvaluationError(Stage.CQL, subjectId, exception.message.toString())
        logger.error(exception) { error.text() }
        return measures.map { MeasureOutcome(it, subjectId, result, error = error) }
    }

    private fun typeAndId(subjectId: String): List<String> =
        subjectId.split("/").takeIf { it.size > 1 }
            ?: throw MeasureValidationException(
                "Unable to determine Subject type for id: $subjectId. SubjectIds must be in the format {subjectType}/{subjectId} (e.g. Patient/123)"
            )

    private companion object {
        const val SUBJECT_LOG_INTERVAL = 100
    }
}
