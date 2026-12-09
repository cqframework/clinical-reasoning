package org.opencds.cqf.fhir.utility.model

import org.opencds.cqf.cql.engine.fhir.model.IBaseFhirModelResolver
import org.opencds.cqf.fhir.context.FhirVersionEnum

expect object FhirModelResolverCache {
    fun baseResolverForVersion(fhirVersionEnum: FhirVersionEnum): IBaseFhirModelResolver
}
