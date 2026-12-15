package org.opencds.cqf.fhir.cql.engine.retrieve

import org.opencds.cqf.cql.engine.runtime.Code
import org.opencds.cqf.cql.engine.runtime.Interval
import org.opencds.cqf.cql.engine.runtime.Value
import org.opencds.cqf.cql.engine.terminology.TerminologyProvider
import org.opencds.cqf.fhir.context.FhirContext
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveSettings.CONVERSION_MODE
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveSettings.SEARCH_FILTER_MODE
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveSettings.TERMINOLOGY_FILTER_MODE
import org.opencds.cqf.fhir.instance.model.api.IBaseResource
import org.opencds.cqf.fhir.model.api.IQueryParameterType
import org.opencds.cqf.fhir.repository.FHIR_COMPARTMENT_HEADER
import org.opencds.cqf.fhir.repository.IRepository
import org.opencds.cqf.fhir.utility.model.FhirModelResolverCache
import org.opencds.cqf.fhir.utility.repository.BaseInMemoryFhirRepository
import org.opencds.cqf.fhir.utility.searchResources

class RepositoryRetrieveProvider(
    private val repository: IRepository,
    terminologyProvider: TerminologyProvider,
    settings: RetrieveSettings,
) : BaseRetrieveProvider(repository.fhirContext(), terminologyProvider, settings) {
    private class SearchConfig {
        /** Each element of each list is OR'd Each */
        val searchParams: MutableMap<String, MutableList<MutableList<IQueryParameterType?>>> =
            mutableMapOf()

        var filter: (IBaseResource?) -> Boolean = { true }
    }

    private val fhirContext: FhirContext = repository.fhirContext()

    /**
     * Whether to convert retrieved resources lazily. Lazy conversion reads resource fields at
     * access time, so AUTO enables it only for a repository known to return value-stable resources
     * — currently a [BaseInMemoryFhirRepository] (bundle-backed, read-only during evaluation). LAZY
     * forces it; EAGER disables it.
     */
    private val convertLazily: Boolean =
        when (retrieveSettings.conversionMode) {
            CONVERSION_MODE.EAGER -> false
            CONVERSION_MODE.LAZY -> true
            CONVERSION_MODE.AUTO -> repository is BaseInMemoryFhirRepository
        }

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
        val config = SearchConfig()
        this.configureTerminology(config, dataType, codePath, codes, valueSet)
        this.configureContext(config, dataType, context, contextPath, contextValue)
        this.configureProfile(config, dataType, templateId)
        this.configureDates(config, dataType, datePath, dateLowPath, dateHighPath, dateRange)

        val headers = headersForContext(context, contextValue)

        val resources = this.repository.searchResources(dataType, config.searchParams, headers)

        val modelResolver =
            FhirModelResolverCache.baseResolverForVersion(fhirContext.getVersion().getVersion())
        return resources
            .filter(config.filter)
            .map { r -> modelResolver.toCqlValue(r, false, convertLazily) }
            .toList()
    }

    // Create headers for the FHIR compartment search (e.g. X-FHIR-Compartment: Patient/123)
    private fun headersForContext(
        context: String?,
        contextValue: Any?,
    ): MutableMap<String?, String?> {
        if (context == null || contextValue == null) {
            return mutableMapOf()
        }

        return mutableMapOf(FHIR_COMPARTMENT_HEADER to "$context/$contextValue")
    }

    private fun configureProfile(config: SearchConfig, dataType: String?, templateId: String?) {
        val mode = this.retrieveSettings.searchParameterMode
        when (mode) {
            SEARCH_FILTER_MODE.FILTER_IN_MEMORY,
            SEARCH_FILTER_MODE.AUTO ->
                config.filter = config.filter.and(filterByTemplateId(dataType, templateId))

            SEARCH_FILTER_MODE.USE_SEARCH_PARAMETERS ->
                populateTemplateSearchParams(config.searchParams, dataType, templateId)
        }
    }

    private fun configureContext(
        config: SearchConfig,
        dataType: String?,
        context: String?,
        contextPath: String?,
        contextValue: Any?,
    ) {
        val mode = this.retrieveSettings.searchParameterMode
        when (mode) {
            SEARCH_FILTER_MODE.FILTER_IN_MEMORY ->
                config.filter =
                    config.filter.and(filterByContext(dataType, context, contextPath, contextValue))

            SEARCH_FILTER_MODE.AUTO,
            SEARCH_FILTER_MODE.USE_SEARCH_PARAMETERS ->
                populateContextSearchParams(
                    config.searchParams,
                    dataType,
                    context,
                    contextPath,
                    contextValue,
                )
        }
    }

    private fun configureTerminology(
        config: SearchConfig,
        dataType: String?,
        codePath: String?,
        codes: Iterable<Code>?,
        valueSet: String?,
    ) {
        val mode = this.retrieveSettings.terminologyParameterMode
        when (mode) {
            TERMINOLOGY_FILTER_MODE.FILTER_IN_MEMORY ->
                config.filter =
                    config.filter.and(filterByTerminology(dataType, codePath, codes, valueSet))

            TERMINOLOGY_FILTER_MODE.AUTO,
            TERMINOLOGY_FILTER_MODE.USE_INLINE_CODES,
            TERMINOLOGY_FILTER_MODE.USE_VALUE_SET_URL ->
                populateTerminologySearchParams(
                    config.searchParams,
                    dataType,
                    codePath,
                    codes,
                    valueSet,
                )
        }
    }

    private fun configureDates(
        config: SearchConfig,
        dataType: String?,
        datePath: String?,
        dateLowPath: String?,
        dateHighPath: String?,
        dateRange: Interval?,
    ) {
        val mode = this.retrieveSettings.searchParameterMode
        when (mode) {
            SEARCH_FILTER_MODE.FILTER_IN_MEMORY,
            SEARCH_FILTER_MODE.AUTO,
            SEARCH_FILTER_MODE.USE_SEARCH_PARAMETERS ->
                populateDateSearchParams(
                    config.searchParams,
                    dataType,
                    datePath,
                    dateLowPath,
                    dateHighPath,
                    dateRange,
                )
        }
    }

    override fun inModifierSupported(
        valueSet: String?,
        resourceName: String?,
        searchParamName: String?,
    ): Boolean {
        // The IN modifier is not currently supported by the ResourceMatcher used by the
        // InMemoryRepository
        return repository !is BaseInMemoryFhirRepository &&
            super.inModifierSupported(valueSet, resourceName, searchParamName)
    }
}
