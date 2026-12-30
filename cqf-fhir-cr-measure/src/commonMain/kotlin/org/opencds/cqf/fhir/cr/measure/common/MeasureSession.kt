package org.opencds.cqf.fhir.cr.measure.common

import io.github.oshai.kotlinlogging.KotlinLogging
import org.hl7.elm.r1.Library
import org.hl7.elm.r1.VersionedIdentifier
import org.opencds.cqf.cql.engine.execution.CqlEngine
import org.opencds.cqf.cql.engine.execution.EvaluationResults
import org.opencds.cqf.cql.engine.runtime.Interval
import org.opencds.cqf.cql.engine.runtime.Value
import org.opencds.cqf.cql.engine.util.ZonedDateTime
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage

private val logger = KotlinLogging.logger {}

/** Libraries that are evaluated together, because they can have the same parameters. */
class LibraryBatch(val libraries: List<VersionedIdentifier>, val parameters: Map<String, Value?>)

/**
 * Evaluates the CQL of a plan's measures on one engine, for any number of subjects. Keep it for as
 * long as the engine is in use, because what is the same for every subject is only found out once.
 *
 * Not thread-safe, like the engine it uses.
 */
class MeasureSession
private constructor(
    private val engine: CqlEngine,
    private val checks: MeasureChecks,
    private val measures: List<PlannedMeasure>,
    private val evaluationTime: ZonedDateTime,
    val reportPeriods: List<Interval?>,
    private val batches: List<LibraryBatch>,
    private val checked: Checked,
) : SubjectCqlSource {

    private class PlannedMeasure(val definition: MeasureDef, val library: VersionedIdentifier)

    /** Filled by the first check, for what did not fail. */
    private class Checked {
        val libraries = HashMap<VersionedIdentifier, Library>()
        val measures = HashMap<Int, CheckedMeasure>()
    }

    /**
     * @param plan names the measures and their libraries
     * @param engine with the subjects' data
     * @param evaluationTime the plan's
     * @param reportPeriods the period of each measure's report, in the order of the plan: its
     *   effective period if its CQL has no period to set, and otherwise what was asked for, or the
     *   default of its CQL, which can be null
     * @param batches all the libraries of the plan. Usually there is one batch.
     */
    constructor(
        plan: EvaluationPlan,
        engine: CqlEngine,
        model: FhirModel,
        evaluationTime: ZonedDateTime,
        reportPeriods: List<Interval?>,
        batches: List<LibraryBatch>,
    ) : this(
        engine,
        MeasureChecks(model),
        plan.measures.map {
            PlannedMeasure(it.definition, VersionedIdentifier().withId(it.library))
        },
        evaluationTime,
        reportPeriods,
        batches,
        Checked(),
    )

    /**
     * The same measures on another engine, without checking them again. Both sessions share what
     * the checks found, so use them on the same thread. Another thread needs a session of its own
     * that is not made from this one.
     *
     * @param other with the same libraries and terminology, but other data
     */
    fun on(other: CqlEngine): MeasureSession =
        MeasureSession(other, checks, measures, evaluationTime, reportPeriods, batches, checked)

    /**
     * A library's failure is not remembered, because it may be passing, such as an unreachable
     * terminology server.
     */
    override fun check(): List<CheckedMeasure> {
        val failures = HashMap<VersionedIdentifier, EvaluationError>()
        for (library in measures.map { it.library }.distinct()) {
            if (library !in checked.libraries) {
                val failure = checks.checkLibrary(library, engine.environment)
                if (failure != null) failures[library] = failure
                else resolve(library)?.let { checked.libraries[library] = it }
            }
        }
        return measures.mapIndexed { i, measure ->
            val failure = failures[measure.library]
            val library = checked.libraries[measure.library]
            when {
                failure != null -> CheckedMeasure(measure.definition, failure)
                library == null -> checks.check(measure.definition, null)
                else -> checked.measures.getOrPut(i) { checks.check(measure.definition, library) }
            }
        }
    }

    /** @return null if there is no such library, which evaluating it reports */
    private fun resolve(library: VersionedIdentifier): Library? =
        try {
            engine.environment.resolveLibrary(library)
        } catch (e: RuntimeException) {
            logger.debug(e) { "Could not resolve library ${library.id}" }
            null
        }

    /**
     * All libraries are evaluated within one context, because the engine drops the expression
     * results that they share when the subject changes.
     */
    override fun <T> evaluate(
        subjectId: String,
        measures: List<CheckedMeasure>,
        use: (SubjectCql) -> T,
    ): T {
        val subject = subjectReference(subjectId)
        val isEnteredContext = engine.state.enterContext(subject.type, subject.id)
        try {
            val libraries =
                this.measures.zip(measures) { planned, checked ->
                    if (checked.isUsable) planned.library else null
                }
            val byLibrary = HashMap<VersionedIdentifier, MeasureCql>()
            for (batch in batches) {
                val needed = batch.libraries.filter { it in libraries }
                if (needed.isNotEmpty()) {
                    byLibrary += evaluate(subject, needed, batch.parameters)
                }
            }
            return use(SubjectCql(subjectId, libraries.map { byLibrary[it] ?: MeasureCql.NONE }))
        } finally {
            engine.state.exitContext(isEnteredContext)
        }
    }

    private fun evaluate(
        subject: SubjectReference,
        needed: List<VersionedIdentifier>,
        batchParameters: Map<String, Value?>,
    ): Map<VersionedIdentifier, MeasureCql> =
        try {
            val results =
                engine.evaluate {
                    needed.forEach { library(it) {} }
                    parameters = batchParameters
                    contextParameter = subject.type to subject.id
                    evaluationDateTime = evaluationTime
                }
            needed.associateWith { resultsOf(it, subject.text, results, batchParameters) }
        } catch (e: Exception) {
            // Nothing could be evaluated, so this concerns every measure
            val failed = MeasureCql.failed(errorOf(subject.text, e))
            needed.associateWith { failed }
        }

    private fun resultsOf(
        library: VersionedIdentifier,
        subjectId: String,
        results: EvaluationResults,
        parameters: Map<String, Value?>,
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
        // Libraries of another batch may have been evaluated by the time that a function is called
        val changed = if (batches.size == 1) emptyMap() else parameters
        val functions =
            checked.libraries[library]?.let { LibraryFunctions(engine, library, it, changed) }
        return MeasureCql(cql, emptyList(), functions)
    }

    private fun errorOf(subjectId: String, exception: Exception): EvaluationError {
        val error = EvaluationError(Stage.CQL, subjectId, exception.message.toString())
        logger.error(exception) { error.text() }
        return error
    }

    /** @param text such as `Patient/123` */
    private class SubjectReference(val text: String, val type: String, val id: String)

    private fun subjectReference(text: String): SubjectReference {
        val parts = text.split("/")
        if (parts.size < 2) {
            throw MeasureValidationException(
                "Unable to determine Subject type for id: $text. SubjectIds must be in the format {subjectType}/{subjectId} (e.g. Patient/123)"
            )
        }
        return SubjectReference(text, type = parts[0], id = parts[1])
    }
}
