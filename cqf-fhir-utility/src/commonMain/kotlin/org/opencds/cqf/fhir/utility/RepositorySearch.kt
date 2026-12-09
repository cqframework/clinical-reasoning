package org.opencds.cqf.fhir.utility

import org.opencds.cqf.fhir.instance.model.api.IBaseResource
import org.opencds.cqf.fhir.model.api.IQueryParameterType
import org.opencds.cqf.fhir.repository.IRepository

/**
 * Searches for resources of [resourceType]. Each [searchParameters] entry maps a parameter name to
 * the list of ANDed conditions; each condition is a list of ORed values.
 */
expect fun IRepository.searchResources(
    resourceType: String,
    searchParameters: Map<String, List<List<IQueryParameterType?>>>,
    headers: Map<String?, String?>,
): Iterable<IBaseResource>
