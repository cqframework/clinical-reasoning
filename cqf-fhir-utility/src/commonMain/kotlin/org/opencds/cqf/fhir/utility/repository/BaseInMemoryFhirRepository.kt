package org.opencds.cqf.fhir.utility.repository

import org.opencds.cqf.fhir.context.FhirContext
import org.opencds.cqf.fhir.instance.model.api.IBaseResource
import org.opencds.cqf.fhir.model.api.IQueryParameterType
import org.opencds.cqf.fhir.repository.IRepository
import org.opencds.cqf.fhir.rest.param.TokenParam
import org.opencds.cqf.fhir.utility.matcher.ResourceMatcher

abstract class BaseInMemoryFhirRepository(protected val context: FhirContext) : IRepository {
    protected val resourceMap: MutableMap<String?, MutableMap<String?, IBaseResource?>> = HashMap()
    protected val resourceMatcher: ResourceMatcher = Repositories.getResourceMatcher(context)

    override fun fhirContext(): FhirContext {
        return this.context
    }

    /**
     * Searches the stored resources of [resourceType]. Each [searchParameters] entry maps a
     * parameter name to a list of ANDed conditions; each condition is a list of ORed values.
     */
    fun searchStoredResources(
        resourceType: String,
        searchParameters: Map<String, List<List<IQueryParameterType?>>>,
    ): List<IBaseResource?> {
        val resourceIdMap = resourceMap.computeIfAbsent(resourceType) { HashMap() }

        if (searchParameters.isEmpty()) {
            return resourceIdMap.values.toList()
        }

        val params = searchParameters.toMutableMap()
        val candidates: Collection<IBaseResource?>
        if (params.containsKey("_id")) {
            // We are consuming the _id parameter in this if statement
            val idQueries = params.remove("_id")!!

            // The _id param can be a list of ids
            val idResources = ArrayList<IBaseResource?>(idQueries.size)
            for (idQuery in idQueries) {
                for (query in idQuery) {
                    if (query is TokenParam) {
                        val r = resourceIdMap[query.getValue()]
                        if (r != null) {
                            idResources.add(r)
                        }
                    }
                }
            }

            candidates = idResources
        } else {
            candidates = resourceIdMap.values
        }

        // Apply the rest of the filters
        val result = ArrayList<IBaseResource?>()
        for (resource in candidates) {
            var include = true
            for ((paramName, values) in params) {
                /*
                 * each individual entry in a list is 'or'd'.
                 * All the lists from each
                 */
                var matches = false
                for (ors in values) {
                    matches =
                        this.resourceMatcher.matches(paramName, ors.toMutableList(), resource!!)
                    if (!matches) {
                        // break if no match, since each list is 'anded' with each other
                        break
                    }
                }
                include = matches

                if (!include) {
                    break
                }
            }

            if (include) {
                result.add(resource)
            }
        }

        return result
    }
}
