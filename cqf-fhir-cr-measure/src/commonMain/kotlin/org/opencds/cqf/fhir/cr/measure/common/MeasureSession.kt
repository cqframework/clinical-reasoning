package org.opencds.cqf.fhir.cr.measure.common

import io.github.oshai.kotlinlogging.KotlinLogging
import org.hl7.elm.r1.VersionedIdentifier
import org.opencds.cqf.cql.engine.execution.CqlEngine
import org.opencds.cqf.cql.engine.execution.EvaluationResults
import org.opencds.cqf.cql.engine.runtime.Interval
import org.opencds.cqf.cql.engine.runtime.Value
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage

private val logger = KotlinLogging.logger {}

/** Evaluates all expressions of libraries for a subject such as `Patient/123`. */
fun interface SubjectEvaluator {
    fun evaluate(libraries: List<VersionedIdentifier>, subjectId: String): EvaluationResults
}

/**
 * Libraries that are evaluated at once, because no parameter has to differ between them.
 *
 * @param parameters to change back to before a function is called. Empty if this is the only group.
 * @param evaluator evaluates on the session's engine, with the parameters of this group
 */
class LibraryGroup(
    val libraries: List<VersionedIdentifier>,
    val parameters: Map<String, Value?>,
    val evaluator: SubjectEvaluator,
)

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
 * @param reportPeriods the period of each measure's report, in the order of the plan: what was
 *   asked for, or else the default of the measure's own CQL, which can be null
 * @param groups all the libraries of the plan. Usually there is one group.
 */
class MeasureSession(
    plan: CqlPlan,
    private val engine: CqlEngine,
    val reportPeriods: List<Interval?>,
    private val groups: List<LibraryGroup>,
) {
    private class PlannedMeasure(val definition: MeasureDef, val library: VersionedIdentifier)

    // In the order of the plan, which can have the same library several times
    private val measures =
        plan.measures.map {
            PlannedMeasure(it.definition, VersionedIdentifier().withId(it.library))
        }

    private val preValidator = MeasureLibraryPreValidator(engine)

    /** The libraries that passed validation, which is all that a session remembers. */
    private val bound = HashMap<VersionedIdentifier, BoundLibrary>()

    /** A library, and what is wrong with those of its measures that cannot be evaluated. */
    private class BoundLibrary(
        /** Null if the library can't be resolved. Evaluating it says why. */
        val functions: FunctionEvaluationHandler?,
        val failures: Map<MeasureDef, EvaluationError>,
    )

    /**
     * Gives each subject its turn: evaluates the CQL of every measure, and has the results used
     * while the engine still is in the subject's context, so that functions can be called.
     *
     * @param subjectIds references to resources of any type, such as `Patient/123`
     * @param use makes something of a subject's results during its turn. Errors that belong to no
     *   subject come first, without one.
     * @param used takes what was made of them, when the turn is over
     */
    fun <R> evaluateEach(subjectIds: Iterable<String?>, use: (SubjectCql) -> R, used: (R) -> Unit) {
        val failures = bind()
        if (failures.any { it != null }) {
            val failed = failures.map { it?.let(MeasureCql::failed) ?: MeasureCql.NONE }
            used(use(SubjectCql(null, failed)))
        }
        // Null for those that cannot be evaluated
        val usable = measures.mapIndexed { i, it -> it.library.takeIf { failures[i] == null } }
        subjectIds.forEachIndexed { i, subjectId ->
            if (i % SUBJECT_LOG_INTERVAL == 0) {
                logger.debug { "Evaluating ${usable.size} measures for subject ${i + 1}" }
            }
            checkNotNull(subjectId) { "SubjectId is required in order to calculate." }
            used(evaluate(subjectId, usable, use))
        }
    }

    /**
     * Checks what does not depend on the subject. A library or measure that cannot be used is left
     * out and has one error, which keeps the original diagnostic. A library's failure is not
     * remembered, because it may be passing, such as an unreachable terminology server.
     *
     * @return what is wrong with each measure, or null if nothing is
     */
    private fun bind(): List<EvaluationError?> {
        val failed = HashMap<VersionedIdentifier, EvaluationError>()
        for (library in measures.map { it.library }.distinct()) {
            if (library !in bound) {
                val failure = preValidator.failureOf(library)
                if (failure == null) bound[library] = bindMeasures(library)
                else failed[library] = failure
            }
        }
        return measures.map {
            failed[it.library] ?: bound[it.library]?.failures?.get(it.definition)
        }
    }

    private fun bindMeasures(library: VersionedIdentifier): BoundLibrary {
        val parameters = groups.first { library in it.libraries }.parameters
        val functions = FunctionEvaluationHandler(engine, library, parameters)
        if (!functions.canResolveLibrary()) {
            return BoundLibrary(null, emptyMap())
        }
        val failures = HashMap<MeasureDef, EvaluationError>()
        for (measure in measures.filter { it.library == library }.map { it.definition }) {
            try {
                functions.bind(measure)
            } catch (e: Exception) {
                val message = "Exception for measure: ${measure.url}, Message: ${e.message}"
                logger.error(e) { message }
                failures[measure] = EvaluationError(Stage.BIND, null, message)
            }
        }
        return BoundLibrary(functions, failures)
    }

    // All libraries are evaluated within one subject context, because the engine drops its cached
    // expression results when the subject changes.
    private fun <R> evaluate(
        subjectId: String,
        usable: List<VersionedIdentifier?>,
        use: (SubjectCql) -> R,
    ): R {
        val libraries = usable.filterNotNull().distinct()
        if (libraries.isEmpty()) {
            return use(SubjectCql(subjectId, usable.map { MeasureCql.NONE }))
        }
        val (type, id) = typeAndId(subjectId)
        val isEnteredContext = engine.state.enterContext(type, id)
        try {
            val byLibrary = evaluateLibraries(subjectId, libraries)
            return use(SubjectCql(subjectId, usable.map { byLibrary[it] ?: MeasureCql.NONE }))
        } finally {
            engine.state.exitContext(isEnteredContext)
        }
    }

    /** What each library returned, for all the measures that use it. */
    private fun evaluateLibraries(
        subjectId: String,
        libraries: List<VersionedIdentifier>,
    ): Map<VersionedIdentifier, MeasureCql> =
        groups
            .map { group -> group to libraries.filter { it in group.libraries } }
            .filter { (_, included) -> included.isNotEmpty() }
            .map { (group, included) -> evaluateGroup(subjectId, included, group.evaluator) }
            .fold(emptyMap()) { all, some -> all + some }

    private fun evaluateGroup(
        subjectId: String,
        libraries: List<VersionedIdentifier>,
        evaluator: SubjectEvaluator,
    ): Map<VersionedIdentifier, MeasureCql> =
        try {
            val results = evaluator.evaluate(libraries, subjectId)
            libraries.associateWith { resultsOf(it, subjectId, results) }
        } catch (e: Exception) {
            // Nothing could be evaluated, so this concerns every measure
            val failed = MeasureCql.failed(errorOf(subjectId, e))
            libraries.associateWith { failed }
        }

    private fun resultsOf(
        library: VersionedIdentifier,
        subjectId: String,
        results: EvaluationResults,
    ): MeasureCql {
        val result = results.getResultFor(library)
        val exception = results.getExceptionFor(library)
        if (result == null && exception == null) {
            val missing =
                IllegalStateException(
                    "Evaluation result in versionless search not found for identifier with ID: ${library.id}"
                )
            return MeasureCql.failed(errorOf(subjectId, missing))
        }
        val cql = result?.takeUnless { it.expressionResults.isEmpty() }?.let(::CqlEvaluationResult)
        if (exception != null) {
            // Functions would fail on the missing expression results, which hides the underlying
            // cause
            return MeasureCql(cql, listOf(errorOf(subjectId, exception)), null)
        }
        return MeasureCql(cql, emptyList(), bound[library]?.functions?.forSubject())
    }

    private fun errorOf(subjectId: String, exception: Exception): EvaluationError {
        val error = EvaluationError(Stage.CQL, subjectId, exception.message.toString())
        logger.error(exception) { error.text() }
        return error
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
