package org.opencds.cqf.fhir.utility

import org.opencds.cqf.fhir.context.FhirContext
import org.opencds.cqf.fhir.fhirpath.IFhirPath

expect object FhirPathCache {
    fun cachedForContext(fhirContext: FhirContext): IFhirPath
}
