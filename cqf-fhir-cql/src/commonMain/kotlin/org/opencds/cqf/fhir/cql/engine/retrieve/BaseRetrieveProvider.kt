package org.opencds.cqf.fhir.cql.engine.retrieve

import io.github.oshai.kotlinlogging.KotlinLogging
import org.opencds.cqf.cql.engine.fhir.searchparam.SearchParameterResolver
import org.opencds.cqf.cql.engine.retrieve.RetrieveProvider
import org.opencds.cqf.cql.engine.runtime.Code
import org.opencds.cqf.cql.engine.runtime.Date
import org.opencds.cqf.cql.engine.runtime.DateTime
import org.opencds.cqf.cql.engine.runtime.Interval
import org.opencds.cqf.cql.engine.terminology.TerminologyProvider
import org.opencds.cqf.cql.engine.terminology.ValueSetInfo
import org.opencds.cqf.fhir.context.FhirContext
import org.opencds.cqf.fhir.context.FhirVersionEnum
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveSettings.PROFILE_MODE
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveSettings.TERMINOLOGY_FILTER_MODE
import org.opencds.cqf.fhir.cql.engine.utility.CodeExtractor
import org.opencds.cqf.fhir.fhirpath.IFhirPath
import org.opencds.cqf.fhir.fhirpath.evaluate
import org.opencds.cqf.fhir.fhirpath.evaluateFirst
import org.opencds.cqf.fhir.instance.model.api.IBase
import org.opencds.cqf.fhir.instance.model.api.IBaseReference
import org.opencds.cqf.fhir.instance.model.api.IBaseResource
import org.opencds.cqf.fhir.instance.model.api.IIdType
import org.opencds.cqf.fhir.instance.model.api.IPrimitiveType
import org.opencds.cqf.fhir.model.api.IQueryParameterType
import org.opencds.cqf.fhir.model.primitive.IdDt
import org.opencds.cqf.fhir.rest.api.RestSearchParameterTypeEnum
import org.opencds.cqf.fhir.rest.param.CompositeParam
import org.opencds.cqf.fhir.rest.param.DateParam
import org.opencds.cqf.fhir.rest.param.ParamPrefixEnum
import org.opencds.cqf.fhir.rest.param.ReferenceParam
import org.opencds.cqf.fhir.rest.param.TokenParam
import org.opencds.cqf.fhir.rest.param.TokenParamModifier
import org.opencds.cqf.fhir.rest.param.UriParam
import org.opencds.cqf.fhir.rest.server.exceptions.InternalErrorException
import org.opencds.cqf.fhir.util.ExtensionUtil
import org.opencds.cqf.fhir.utility.FhirPathCache

private val logger = KotlinLogging.logger {}

internal fun MutableMap<String, MutableList<MutableList<IQueryParameterType?>>>.add(
    name: String,
    orList: MutableList<IQueryParameterType?>,
) {
    getOrPut(name) { mutableListOf() }.add(orList)
}

internal fun ((IBaseResource?) -> Boolean).and(
    other: (IBaseResource?) -> Boolean
): (IBaseResource?) -> Boolean = { this(it) && other(it) }

abstract class BaseRetrieveProvider
protected constructor(
    fhirContext: FhirContext,
    protected val terminologyProvider: TerminologyProvider,
    val retrieveSettings: RetrieveSettings,
) : RetrieveProvider {
    val fhirVersion = fhirContext.getVersion().getVersion()
    protected val codeUtil = CodeExtractor(fhirContext)
    protected val fhirPath: IFhirPath = FhirPathCache.cachedForContext(fhirContext)
    private val resolver = SearchParameterResolver(fhirContext)

    fun filterByTemplateId(dataType: String?, templateId: String?): (IBaseResource?) -> Boolean {
        val profileMode = this.retrieveSettings.profileMode
        if (profileMode == PROFILE_MODE.OFF) {
            return { true }
        }

        if (
            templateId == null ||
                templateId.startsWith("http://hl7.org/fhir/StructureDefinition/$dataType")
        ) {
            logger.debug {
                "No profile-specific template id specified. Returning unfiltered resources."
            }
            return { true }
        }

        if (profileMode == PROFILE_MODE.DECLARED || profileMode == PROFILE_MODE.OPTIONAL) {
            return predicate@{ res ->

                // DECLARED == require a declared profile to be there, and use it.
                // OPTIONAL == use the profile if it's there, but don't require it
                if (res!!.getMeta().getProfile().isEmpty()) {
                    return@predicate profileMode == PROFILE_MODE.OPTIONAL
                }

                for (profile in res.getMeta().getProfile()) {
                    if (profile.hasValue() && profile.getValueAsString() == templateId) {
                        return@predicate true
                    }
                }
                false
            }
        }

        // Should never see TRUST, since that should be handled by the repository.
        // ENFORCED is not yet supported.
        throw UnsupportedOperationException("$profileMode profile mode is not yet supported.")
    }

    fun filterByContext(
        dataType: String?,
        context: String?,
        contextPath: String?,
        contextValue: Any?,
    ): (IBaseResource?) -> Boolean {
        if (context == null || contextValue == null || contextPath == null) {
            logger.debug {
                "Unable to relate $dataType to $context context with contextPath: $contextPath and contextValue: $contextValue. Returning unfiltered resources."
            }
            return { true }
        }

        return predicate@{ res ->
            val resContextValue = this.fhirPath.evaluateFirst(res, contextPath)
            if (resContextValue is IIdType) {
                var id = resContextValue.getIdPart()

                if (id == null) {
                    logger.debug { "Found null id for $dataType resource. Skipping." }
                    return@predicate false
                }

                if (id.startsWith("urn:")) {
                    logger.debug { "Found $dataType with urn: prefix. Stripping." }
                    id = stripUrnScheme(id)
                }
                if (id != contextValue) {
                    logger.debug { "Found $dataType with id $id. Skipping." }
                    return@predicate false
                }
            } else if (resContextValue is IBaseReference) {
                var reference = resContextValue.getReferenceElement().getValue()
                if (reference == null) {
                    logger.debug { "Found null reference for $dataType resource. Skipping." }
                    return@predicate false
                }

                if (reference.startsWith("urn:")) {
                    logger.debug {
                        "Found reference on $dataType resource with urn: prefix. Stripping."
                    }
                    reference = stripUrnScheme(reference)
                }

                if (reference.contains("/")) {
                    reference = reference.split("/")[1]
                }

                if (reference != contextValue) {
                    logger.debug { "Found $dataType with reference $reference. Skipping." }
                    return@predicate false
                }
            } else {
                val reference = this.fhirPath.evaluateFirst(res, "reference")
                if (reference == null) {
                    logger.debug { "Found $dataType resource unrelated to context. Skipping." }
                    return@predicate false
                }

                var referenceString = (reference as IPrimitiveType<*>).getValueAsString()!!
                if (referenceString.startsWith("urn:")) {
                    logger.debug {
                        "Found reference on $dataType resource with urn: prefix. Stripping."
                    }
                    referenceString = stripUrnScheme(referenceString)
                }

                if (referenceString.contains("/")) {
                    referenceString = referenceString.substring(referenceString.indexOf("/") + 1)
                }

                if (referenceString != contextValue) {
                    logger.debug {
                        "Found $dataType resource for context value: $referenceString when expecting: $contextValue. Skipping."
                    }
                    return@predicate false
                }
            }
            true
        }
    }

    fun filterByTerminology(
        dataType: String?,
        codePath: String?,
        codes: Iterable<Code>?,
        valueSet: String?,
    ): (IBaseResource?) -> Boolean {
        if (codes == null && valueSet == null) {
            return { true }
        }

        if (codePath == null) {
            return { true }
        }

        return predicate@{ res ->
            val values = this.fhirPath.evaluate(res, codePath)
            if (values.size == 1) {
                if (values[0] is IPrimitiveType<*>) {
                    return@predicate isPrimitiveMatch(
                        dataType,
                        values[0] as IPrimitiveType<*>?,
                        codes,
                    )
                }

                if (values[0].fhirType() == "CodeableConcept") {
                    val codeValueSet = getValueSetFromCode(values[0])
                    if (codeValueSet != null) {
                        // TODO: If the value sets are not equal by name, test whether they have the
                        // same expansion...
                        return@predicate codeValueSet == valueSet
                    }
                }
            }

            val resourceCodes = this.codeUtil.getElmCodesFromObject(values)
            anyCodeMatch(resourceCodes, codes) || anyCodeInValueSet(resourceCodes, valueSet)
        }
    }

    private fun stripUrnScheme(uri: String): String {
        return if (uri.startsWith("urn:uuid:")) {
            uri.substring(9)
        } else if (uri.startsWith("urn:oid:")) {
            uri.substring(8)
        } else {
            uri
        }
    }

    private fun anyCodeMatch(left: Iterable<Code>?, right: Iterable<Code>?): Boolean {
        if (left == null || right == null) {
            return false
        }

        for (code in left) {
            for (otherCode in right) {
                if (
                    code.code != null &&
                        code.code == otherCode.code &&
                        code.system != null &&
                        code.system == otherCode.system
                ) {
                    return true
                }
            }
        }

        return false
    }

    fun anyCodeInValueSet(codes: Iterable<Code>?, valueSet: String?): Boolean {
        if (codes == null || valueSet == null) {
            return false
        }

        val valueSetInfo = ValueSetInfo().withId(valueSet)
        for (code in codes) {
            if (this.terminologyProvider.`in`(code, valueSetInfo)) {
                return true
            }
        }

        return false
    }

    /**
     * Special case filtering to handle "codes" that are actually ids. This is a workaround to
     * handle filtering by Id.
     */
    private fun isPrimitiveMatch(
        dataType: String?,
        code: IPrimitiveType<*>?,
        codes: Iterable<Code>?,
    ): Boolean {
        if (code == null || codes == null) {
            return false
        }

        // This handles the case that the value is a reference such as "Medication/med-id"
        val primitiveString = code.getValueAsString()!!.replace("$dataType/", "")
        for (c in codes) {
            if (c.code == primitiveString) {
                return true
            }
        }

        return false
    }

    // Super hackery, just to get this running for connectathon
    private fun getValueSetFromCode(
        base: IBase
    ): String? { // what valuesets is it a part of, but just picking one, why not done
        // association Chris
        val ext =
            ExtensionUtil.getExtensionByUrl(
                base,
                "http://hl7.org/fhir/us/qicore/StructureDefinition/qicore-notDoneValueSet",
            )
        if (ext != null && ext.getValue() != null && ext.getValue() is IPrimitiveType<*>) {
            return (ext.getValue() as IPrimitiveType<*>).getValueAsString()
        }
        return null
    }

    fun populateTemplateSearchParams(
        searchParams: MutableMap<String, MutableList<MutableList<IQueryParameterType?>>>,
        dataType: String?,
        templateId: String?,
    ) {
        if (
            this.retrieveSettings.profileMode != PROFILE_MODE.OFF &&
                !templateId.isNullOrBlank() &&
                !templateId.startsWith("http://hl7.org/fhir/StructureDefinition/$dataType")
        ) {
            val profileParam =
                if (this.fhirVersion.isOlderThan(FhirVersionEnum.R5)) UriParam(templateId)
                else ReferenceParam(templateId)
            searchParams.add("_profile", mutableListOf(profileParam))
        }
    }

    fun populateContextSearchParams(
        searchParams: MutableMap<String, MutableList<MutableList<IQueryParameterType?>>>,
        dataType: String?,
        context: String?,
        contextPath: String?,
        contextValue: Any?,
    ) {
        if (contextPath.isNullOrEmpty() || contextValue == null) {
            return
        }

        val ref =
            if (!context.isNullOrBlank()) IdDt(contextValue as String).withResourceType(context)
            else IdDt(contextValue as String)
        val sp =
            this.resolver.getSearchParameterDefinition(dataType, contextPath)
                ?: throw InternalErrorException(RESOLVED_SP_DEF_NULL)

        // Self-references are token params.
        if (sp.getName() == "_id") {
            searchParams.add(sp.getName(), mutableListOf(TokenParam(contextValue)))
        } else {
            searchParams.add(sp.getName(), mutableListOf(ReferenceParam(ref.getValue()!!)))
        }
    }

    fun populateTerminologySearchParams(
        searchParams: MutableMap<String, MutableList<MutableList<IQueryParameterType?>>>,
        dataType: String?,
        codePath: String?,
        codes: Iterable<Code>?,
        valueSet: String?,
    ) {
        if (codePath.isNullOrEmpty()) {
            return
        }

        val sp =
            this.resolver.getSearchParameterDefinition(
                dataType,
                codePath,
                RestSearchParameterTypeEnum.TOKEN,
            ) ?: throw InternalErrorException(RESOLVED_SP_DEF_NULL)
        if (codes != null) {
            val codeList = mutableListOf<IQueryParameterType?>()
            for (code in codes) {
                codeList.add(TokenParam(code.system, code.code))
            }
            searchParams.add(sp.getName(), codeList)
        } else if (valueSet != null) {
            val shouldUseInCodeModifier = shouldUseInCodeModifier(valueSet, dataType, sp.getName())
            if (shouldUseInCodeModifier) {
                // Use the in modifier e.g. Observation?code:in=valueSetUrl
                searchParams.add(
                    sp.getName(),
                    mutableListOf(
                        TokenParam().setModifier(TokenParamModifier.IN).setValue(valueSet)
                    ),
                )
            } else {
                // Inline the codes into the retrieve e.g. Observation?code=system|code,system|code
                val codeList = mutableListOf<IQueryParameterType?>()
                for (code in this.terminologyProvider.expand(ValueSetInfo().withId(valueSet))) {
                    codeList.add(TokenParam(code.system, code.code))
                }
                searchParams.add(sp.getName(), codeList)
            }
        }
    }

    protected fun shouldUseInCodeModifier(
        valueSet: String?,
        resourceName: String?,
        searchParamName: String?,
    ): Boolean {
        return this.retrieveSettings.terminologyParameterMode ==
            TERMINOLOGY_FILTER_MODE.USE_VALUE_SET_URL ||
            (this.retrieveSettings.terminologyParameterMode == TERMINOLOGY_FILTER_MODE.AUTO &&
                inModifierSupported(valueSet, resourceName, searchParamName))
    }

    protected open fun inModifierSupported(
        valueSet: String?,
        resourceName: String?,
        searchParamName: String?,
    ): Boolean {
        // TODO: Check valueSet in the capability statement,
        // also check that the selected search parameter supports that modifier.
        return true
    }

    fun populateDateSearchParams(
        searchParams: MutableMap<String, MutableList<MutableList<IQueryParameterType?>>>,
        dataType: String?,
        dateParamName: String?,
        dateLowPath: String?,
        dateHighPath: String?,
        dateRange: Interval?,
    ) {
        if (dateParamName == null && dateHighPath == null && dateRange == null) {
            return
        }

        checkNotNull(dateRange) {
            "A date range must be provided when filtering using date parameters"
        }

        val start: org.opencds.cqf.cql.engine.util.Date?
        val end: org.opencds.cqf.cql.engine.util.Date?
        if (dateRange.start is DateTime) {
            start = (dateRange.start as DateTime).toJavaDate()
            val dateRangeEnd = dateRange.end ?: throw InternalErrorException(RESOLVED_SP_DEF_NULL)
            end = (dateRangeEnd as DateTime).toJavaDate()
        } else if (dateRange.start is Date) {
            start = (dateRange.start as Date).toJavaDate()
            val dateRangeEnd = dateRange.end ?: throw InternalErrorException(RESOLVED_SP_DEF_NULL)
            end = (dateRangeEnd as Date).toJavaDate()
        } else {
            throw UnsupportedOperationException(
                "Expected Interval of type Date or DateTime, found ${dateRange.start?.let { it::class.simpleName }}"
            )
        }

        if (!dateParamName.isNullOrBlank()) {
            val sp =
                this.resolver.getSearchParameterDefinition(dataType, dateParamName)
                    ?: throw InternalErrorException(RESOLVED_SP_DEF_NULL)

            // a date range is a search && condition - so we'll use a composite
            val gte = DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start)
            val lte = DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end)

            searchParams.add(sp.getName(), mutableListOf(CompositeParam(gte, lte)))
        } else if (!dateLowPath.isNullOrBlank()) {
            val dateRangeParam = mutableListOf<IQueryParameterType?>()
            val dateParam = DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start)
            dateRangeParam.add(dateParam)
            val sp =
                this.resolver.getSearchParameterDefinition(dataType, dateLowPath)
                    ?: throw InternalErrorException(RESOLVED_SP_DEF_NULL)

            searchParams.add(sp.getName(), dateRangeParam)
        } else if (!dateHighPath.isNullOrBlank()) {
            val dateRangeParam = mutableListOf<IQueryParameterType?>()
            val dateParam = DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end)
            dateRangeParam.add(dateParam)
            val sp =
                this.resolver.getSearchParameterDefinition(dataType, dateHighPath)
                    ?: throw InternalErrorException(RESOLVED_SP_DEF_NULL)

            searchParams.add(sp.getName(), dateRangeParam)
        } else {
            error("A date path must be provided when filtering using date parameters")
        }
    }

    companion object {
        const val RESOLVED_SP_DEF_NULL = "resolved search parameter definition is null"
    }
}
