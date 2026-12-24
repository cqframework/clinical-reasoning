package org.opencds.cqf.fhir.cr.measure.common

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlin.jvm.JvmName
import org.hl7.elm.r1.VersionedIdentifier
import org.opencds.cqf.cql.engine.execution.CqlEngine
import org.opencds.cqf.cql.engine.execution.EvaluationResults
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage

private val logger = KotlinLogging.logger {}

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
    private val validLibraries = HashSet<VersionedIdentifier>()
    private val functionHandlers = HashMap<VersionedIdentifier, FunctionEvaluationHandler>()
    private val unusableMeasures = LinkedHashMap<MeasureDef, EvaluationError>()

    /**
     * Evaluates every measure for each subject in turn.
     *
     * @param subjectIds subject references, such as `Patient/123`
     * @return the CQL results and errors for each measure
     */
    fun evaluate(subjectIds: List<String?>): CompositeEvaluationResultsPerMeasure {
        val results = CompositeEvaluationResultsPerMeasure.builder()
        val libraries = bind(results)
        if (libraries.isNotEmpty()) {
            for (subjectId in subjectIds) {
                evaluateSubject(requireSubject(subjectId), libraries, results)
            }
        }
        return results.build()
    }

    /**
     * Evaluates every measure for each subject in turn, passing on each subject's results before
     * evaluating the next. Errors that belong to no subject come first, with a null subject.
     */
    fun evaluateEach(subjectIds: Iterable<String?>, results: SubjectResultsConsumer) {
        val builder = CompositeEvaluationResultsPerMeasure.builder()
        val libraries = bind(builder)
        val bindErrors = builder.build()
        if (bindErrors.errorsPerMeasure.isNotEmpty()) {
            results.accept(null, bindErrors)
        }
        subjectIds.forEachIndexed { i, subjectId ->
            if (i % SUBJECT_LOG_INTERVAL == 0) {
                logger.debug { "Evaluating ${libraries.size} libraries for subject ${i + 1}" }
            }
            val ofSubject = CompositeEvaluationResultsPerMeasure.builder()
            if (libraries.isNotEmpty()) {
                evaluateSubject(requireSubject(subjectId), libraries, ofSubject)
            }
            results.accept(requireSubject(subjectId), ofSubject.build())
        }
    }

    private fun requireSubject(subjectId: String?): String =
        checkNotNull(subjectId) { "SubjectId is required in order to calculate." }

    /**
     * Checks what does not depend on the subject. A library or measure that cannot be used has its
     * error recorded and is left out, which keeps the original diagnostic. A library's failure is
     * not remembered, because it may be passing, such as an unreachable terminology server.
     *
     * @return the libraries to evaluate
     */
    private fun bind(
        results: CompositeEvaluationResultsPerMeasure.Builder
    ): List<VersionedIdentifier> {
        if (!validLibraries.containsAll(measuresByLibrary.keys)) {
            val failed = preValidator.validate(measuresByLibrary, results)
            measuresByLibrary.keys
                .filter { it !in failed && validLibraries.add(it) }
                .forEach(::bindMeasures)
        }
        unusableMeasures.forEach { (measure, error) -> results.addError(measure, error) }
        return measuresByLibrary.entries
            .filter { (library, measures) ->
                library in validLibraries && !unusableMeasures.keys.containsAll(measures)
            }
            .map { it.key }
    }

    private fun bindMeasures(library: VersionedIdentifier) {
        val functions = FunctionEvaluationHandler(engine, library)
        if (!functions.canResolveLibrary()) {
            // Evaluating it says why
            return
        }
        functionHandlers[library] = functions
        for (measure in measuresByLibrary.getValue(library)) {
            try {
                functions.bind(measure)
            } catch (e: Exception) {
                val message = "Exception for measure: ${measure.url}, Message: ${e.message}"
                unusableMeasures[measure] = EvaluationError(Stage.BIND, null, message)
                logger.error(e) { message }
            }
        }
    }

    // All libraries are evaluated within one subject context, because the engine drops its cached
    // expression results when the subject changes.
    private fun evaluateSubject(
        subjectId: String,
        libraries: List<VersionedIdentifier>,
        results: CompositeEvaluationResultsPerMeasure.Builder,
    ) {
        val (type, id) = typeAndId(subjectId)
        var isEnteredContext = false
        try {
            isEnteredContext = engine.state.enterContext(type, id)
            val evaluated = evaluator.evaluate(libraries, subjectId)
            libraries.forEach { addLibraryResults(it, subjectId, type, evaluated, results) }
        } catch (e: Exception) {
            // Nothing could be evaluated, so this concerns every measure
            addError(usable(measuresByLibrary.values.flatten()), subjectId, e, results)
        } finally {
            engine.state.exitContext(isEnteredContext)
        }
    }

    private fun addLibraryResults(
        library: VersionedIdentifier,
        subjectId: String,
        subjectType: String,
        evaluated: EvaluationResults,
        results: CompositeEvaluationResultsPerMeasure.Builder,
    ) {
        val measures = usable(measuresByLibrary.getValue(library))
        val result = evaluated.getResultFor(library)
        val exception = evaluated.getExceptionFor(library)
        if (exception != null) {
            // Functions would fail on the missing expression results, which hides the underlying
            // cause
            measures.forEach { results.addResult(it, subjectId, result, emptyList()) }
            addError(measures, subjectId, exception, results)
            return
        }
        if (result == null) {
            val missing =
                IllegalStateException(
                    "Evaluation result in versionless search not found for identifier with ID: ${library.id}"
                )
            addError(measures, subjectId, missing, results)
            return
        }

        val functions = functionHandlers.getValue(library)
        functions.startSubject()
        for (measure in measures) {
            // What is wrong with one measure does not concern the others, even in the same library
            try {
                results.addResult(
                    measure,
                    subjectId,
                    result,
                    functions.evaluate(measure, result, subjectType),
                )
            } catch (e: Exception) {
                addError(listOf(measure), subjectId, e, results)
            }
        }
    }

    private fun addError(
        measures: List<MeasureDef>,
        subjectId: String,
        exception: Exception,
        results: CompositeEvaluationResultsPerMeasure.Builder,
    ) {
        val error = EvaluationError(Stage.CQL, subjectId, exception.message.toString())
        measures.forEach { results.addError(it, error) }
        logger.error(exception) { error.text() }
    }

    private fun usable(measures: List<MeasureDef>): List<MeasureDef> =
        measures.filter { it !in unusableMeasures }

    private fun typeAndId(subjectId: String): List<String> =
        subjectId.split("/").takeIf { it.size > 1 }
            ?: throw MeasureValidationException(
                "Unable to determine Subject type for id: $subjectId. SubjectIds must be in the format {subjectType}/{subjectId} (e.g. Patient/123)"
            )

    private companion object {
        const val SUBJECT_LOG_INTERVAL = 100
    }
}
