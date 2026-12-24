package org.opencds.cqf.fhir.cr.measure.common

import io.github.oshai.kotlinlogging.KotlinLogging
import org.cqframework.cql.cql2elm.CqlCompilerException
import org.hl7.elm.r1.Library
import org.hl7.elm.r1.VersionedIdentifier
import org.opencds.cqf.cql.engine.execution.CqlEngine
import org.opencds.cqf.cql.engine.terminology.ValueSetInfo

private val logger = KotlinLogging.logger {}

/**
 * Checks what a measure's library needs before any subject is evaluated: that it compiles, and that
 * its value sets exist.
 *
 * A library that fails should be left out. Evaluating it gives errors about missing expression
 * results, which hide the cause.
 */
class MeasureLibraryPreValidator(private val engine: CqlEngine) {

    /**
     * @return the first reason that the library cannot be used, or null if there is none. A library
     *   that cannot be found has none, because evaluating it says so.
     */
    fun failureOf(library: VersionedIdentifier): EvaluationError? {
        val failure = findFirstFailure(library) ?: return null
        val message = "Exception for library: ${library.id}, Message: ${failure.message}"
        logger.error(failure) { message }
        return EvaluationError(EvaluationError.Stage.BIND, null, message)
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
