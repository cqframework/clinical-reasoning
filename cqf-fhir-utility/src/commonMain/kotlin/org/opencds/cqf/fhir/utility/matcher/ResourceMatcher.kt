package org.opencds.cqf.fhir.utility.matcher

import org.opencds.cqf.fhir.context.RuntimeSearchParam
import org.opencds.cqf.fhir.instance.model.api.IBaseResource
import org.opencds.cqf.fhir.model.api.IQueryParameterType

expect interface ResourceMatcher {
    fun addCustomParameter(searchParam: RuntimeSearchParam?)

    /** The list here is an OR list. Meaning, if any element matches it's a match. */
    open fun matches(
        name: String?,
        params: MutableList<IQueryParameterType?>?,
        resource: IBaseResource,
    ): Boolean
}
