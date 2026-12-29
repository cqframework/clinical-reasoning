package org.opencds.cqf.fhir.cql.engine.retrieve

import org.opencds.cqf.cql.engine.data.DataProvider
import org.opencds.cqf.cql.engine.runtime.Code
import org.opencds.cqf.cql.engine.runtime.Interval
import org.opencds.cqf.cql.engine.runtime.Value

/**
 * Remembers the results of retrieves, so that expressions and libraries that ask for the same data
 * share one search. The engine's own cache is per expression definition, so it does not cover two
 * definitions that contain the same retrieve.
 *
 * Results for a subject are dropped when a different subject's data is requested, so memory does
 * not grow with the number of subjects. Results that belong to no subject are kept for the life of
 * this provider.
 *
 * Use it only while the underlying data does not change, such as for the duration of one operation.
 * Not thread-safe, like the engine it serves.
 */
class RetrieveCachingDataProvider(private val inner: DataProvider) : DataProvider by inner {

    private data class RetrieveKey(
        val context: String?,
        val contextPath: String?,
        val contextValue: String?,
        val dataType: String,
        val templateId: String?,
        val codePath: String?,
        val codes: List<Code>?,
        val valueSet: String?,
        val datePath: String?,
        val dateLowPath: String?,
        val dateHighPath: String?,
        val dateRange: Interval?,
    )

    private val subjectResults = HashMap<RetrieveKey, List<Value?>?>()
    private val sharedResults = HashMap<RetrieveKey, List<Value?>?>()
    private var subject: Pair<String?, String>? = null

    override fun retrieve(
        context: String?,
        contextPath: String?,
        contextValue: String?,
        dataType: String,
        templateId: String?,
        codePath: String?,
        codes: Iterable<Code>?,
        valueSet: String?,
        datePath: String?,
        dateLowPath: String?,
        dateHighPath: String?,
        dateRange: Interval?,
    ): Iterable<Value?>? {
        val key =
            RetrieveKey(
                context,
                contextPath,
                contextValue,
                dataType,
                templateId,
                codePath,
                codes?.toList(),
                valueSet,
                datePath,
                dateLowPath,
                dateHighPath,
                dateRange,
            )

        val results = resultsFor(context, contextValue)
        // A null result is a valid answer, so test for the key and not the value
        if (!results.containsKey(key)) {
            results[key] =
                inner
                    .retrieve(
                        context,
                        contextPath,
                        contextValue,
                        dataType,
                        templateId,
                        codePath,
                        key.codes,
                        valueSet,
                        datePath,
                        dateLowPath,
                        dateHighPath,
                        dateRange,
                    )
                    ?.toList()
        }
        return results[key]
    }

    private fun resultsFor(
        context: String?,
        contextValue: String?,
    ): MutableMap<RetrieveKey, List<Value?>?> {
        if (contextValue == null) {
            return sharedResults
        }
        val requested = context to contextValue
        if (subject != requested) {
            subjectResults.clear()
            subject = requested
        }
        return subjectResults
    }
}
