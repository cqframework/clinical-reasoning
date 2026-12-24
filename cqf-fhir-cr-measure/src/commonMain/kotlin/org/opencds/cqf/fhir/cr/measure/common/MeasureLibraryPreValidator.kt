package org.opencds.cqf.fhir.cr.measure.common

import io.github.oshai.kotlinlogging.KotlinLogging
import org.cqframework.cql.cql2elm.CqlCompilerException
import org.hl7.elm.r1.Library
import org.hl7.elm.r1.VersionedIdentifier
import org.opencds.cqf.cql.engine.execution.CqlEngine
import org.opencds.cqf.cql.engine.terminology.ValueSetInfo

private val logger = KotlinLogging.logger {}

/**
 * Static pre-validation pass for measure libraries. Resolves each library, captures fatal compile
 * errors, and walks the compiled ELM ValueSet references to confirm they exist in the terminology
 * provider — all before any per-subject CQL evaluation runs.
 *
 * Libraries with fatal compile errors or unresolvable ValueSet references are recorded as errors
 * against their bound measure defs and returned in the failed-set so the caller can exclude them
 * from per-subject CQL evaluation. This avoids that function-based stratifier evaluation observes
 * missing expression results at runtime and throws a higher-level "Expression result: <pop> is
 * missing" error that hides the underlying cause.
 *
 * Hard library-resolution failures (e.g. `CqlIncludeException` for a missing CQL source) still
 * propagate to the runtime CQL path.
 */
class MeasureLibraryPreValidator(private val engine: CqlEngine) {

    /**
     * Validate compile-time integrity for every library bound to the given measure defs.
     *
     * @param measuresByLibrary the measures that use each library
     * @param results builder to record per-library validation errors against measure defs
     * @return library identifiers that failed validation (caller should exclude them from
     *   per-subject CQL evaluation)
     */
    fun validate(
        measuresByLibrary: Map<VersionedIdentifier, List<MeasureDef>>,
        results: CompositeEvaluationResultsPerMeasure.Builder,
    ): Set<VersionedIdentifier> {
        val failed = HashSet<VersionedIdentifier>()
        for ((library, measures) in measuresByLibrary) {
            val failure = findFirstFailure(library) ?: continue
            val message = "Exception for library: ${library.id}, Message: ${failure.message}"
            val error = EvaluationError(EvaluationError.Stage.BIND, null, message)
            measures.forEach { results.addError(it, error) }
            logger.error(failure) { message }
            failed += library
        }
        return failed
    }

    private fun findFirstFailure(library: VersionedIdentifier): RuntimeException? {
        val compileErrors = ArrayList<CqlCompilerException>()
        val compiled =
            try {
                engine.environment.libraryManager!!.resolveLibrary(library, compileErrors)
            } catch (_: RuntimeException) {
                // Hard failures (missing library source, etc.) preserve the existing
                // throw-at-runtime contract for callers that rely on the exception type.
                return null
            }
        return compileErrors.firstOrNull { it.severity == CqlCompilerException.ErrorSeverity.Error }
            ?: compiled.library?.let { findFirstUnresolvableValueSet(it) }
    }

    private fun findFirstUnresolvableValueSet(library: Library): RuntimeException? {
        for (valueSet in library.valueSets?.def.orEmpty()) {
            val id = valueSet.id ?: continue
            try {
                engine.environment.terminologyProvider!!.expand(
                    ValueSetInfo().withId(id).withVersion(valueSet.version)
                )
            } catch (e: RuntimeException) {
                return e
            }
        }
        return null
    }
}
