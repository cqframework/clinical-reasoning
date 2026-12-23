package org.opencds.cqf.fhir.cql

import org.opencds.cqf.cql.engine.debug.DebugMap
import org.opencds.cqf.cql.engine.execution.CqlEngine

// TODO: Eventually, the cql-engine needs to expose these itself.
class CqlEngineOptions {
    var options = mutableSetOf<CqlEngine.Options>()
    var isDebugLoggingEnabled: Boolean = false
    var debugMap: DebugMap? = null
    private var shouldExpandValueSets = false
    var pageSize: Int? = null
    var maxCodesPerQuery: Int? = null
    var queryBatchThreshold: Int? = null
    var isEnableHedisCompatibilityMode: Boolean = false

    var isProfilingEnabled: Boolean
        get() = this.options.contains(CqlEngine.Options.EnableProfiling)
        set(enabled) {
            if (enabled) {
                this.options.add(CqlEngine.Options.EnableProfiling)
            } else {
                this.options.remove(CqlEngine.Options.EnableProfiling)
            }
        }

    var isTracingEnabled: Boolean
        get() = this.options.contains(CqlEngine.Options.EnableTracing)
        set(enabled) {
            if (enabled) {
                this.options.add(CqlEngine.Options.EnableTracing)
            } else {
                this.options.remove(CqlEngine.Options.EnableTracing)
            }
        }

    var isCoverageEnabled: Boolean
        get() = this.options.contains(CqlEngine.Options.EnableCoverageCollection)
        set(enabled) {
            if (enabled) {
                this.options.add(CqlEngine.Options.EnableCoverageCollection)
            } else {
                this.options.remove(CqlEngine.Options.EnableCoverageCollection)
            }
        }

    var isDetailedTracingEnabled: Boolean
        get() = this.options.contains(CqlEngine.Options.EnableDetailedTracing)
        set(enabled) {
            if (enabled) {
                this.options.add(CqlEngine.Options.EnableDetailedTracing)
            } else {
                this.options.remove(CqlEngine.Options.EnableDetailedTracing)
            }
        }

    /**
     * Disables the engine's global evaluated-resources collection
     * ([CqlEngine.Options.DisableEvaluatedResourcesCollection]).
     *
     * This is a memory lever: the engine otherwise retains every resource touched during an
     * evaluation for the whole run. Off by default. **Measure evaluation populates
     * `MeasureReport.evaluatedResource` from the per-expression evaluated-resources, so only enable
     * this once it has been verified not to empty that output** (see
     * EvaluatedResourcesCollectionToggleTest).
     */
    var isEvaluatedResourcesCollectionDisabled: Boolean
        get() = this.options.contains(CqlEngine.Options.DisableEvaluatedResourcesCollection)
        set(disabled) {
            if (disabled) {
                this.options.add(CqlEngine.Options.DisableEvaluatedResourcesCollection)
            } else {
                this.options.remove(CqlEngine.Options.DisableEvaluatedResourcesCollection)
            }
        }

    fun shouldExpandValueSets(): Boolean {
        return this.shouldExpandValueSets
    }

    fun setShouldExpandValueSets(shouldExpandValueSets: Boolean) {
        this.shouldExpandValueSets = shouldExpandValueSets
    }

    override fun toString(): String {
        return listOf(
                "options=$options",
                "isDebugLoggingEnabled=$isDebugLoggingEnabled",
                "debugMap=" + (if (debugMap != null) "configured" else "null"),
                "shouldExpandValueSets=$shouldExpandValueSets",
                "pageSize=$pageSize",
                "maxCodesPerQuery=$maxCodesPerQuery",
                "queryBatchThreshold=$queryBatchThreshold",
                "enableHedisCompatibilityMode=" + this.isEnableHedisCompatibilityMode,
            )
            .joinToString(", ", CqlEngineOptions::class.simpleName + "[", "]")
    }

    companion object {
        @JvmStatic
        fun defaultOptions(): CqlEngineOptions {
            val result = CqlEngineOptions()
            result.options.add(CqlEngine.Options.EnableExpressionCaching)
            return result
        }
    }
}
