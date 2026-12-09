package org.opencds.cqf.fhir.utility

import com.google.common.collect.HashMultimap
import org.hl7.fhir.instance.model.api.IBaseBundle
import org.opencds.cqf.fhir.instance.model.api.IBaseResource
import org.opencds.cqf.fhir.model.api.IQueryParameterType
import org.opencds.cqf.fhir.repository.IRepository
import org.opencds.cqf.fhir.utility.iterable.BundleMappingIterable

actual fun IRepository.searchResources(
    resourceType: String,
    searchParameters: Map<String, List<List<IQueryParameterType?>>>,
    headers: Map<String?, String?>,
): Iterable<IBaseResource> {
    val fhirContext = fhirContext()
    val resourceClass = fhirContext.getResourceDefinition(resourceType).implementingClass

    @Suppress("UNCHECKED_CAST")
    val bundleClass =
        fhirContext.getResourceDefinition("Bundle").implementingClass as Class<out IBaseBundle>

    val multimap = HashMultimap.create<String, List<IQueryParameterType?>>()
    for ((name, andList) in searchParameters) {
        for (orList in andList) {
            multimap.put(name, orList.toMutableList())
        }
    }

    val bundle = search(bundleClass, resourceClass, multimap, headers)
    val iterable = BundleMappingIterable(this, bundle) { obj -> obj!!.resource }
    return Iterable { iterable.iterator().asSequence().map { it!! }.iterator() }
}
