package org.opencds.cqf.fhir.cql.engine.utility

import org.opencds.cqf.cql.engine.runtime.Code
import org.opencds.cqf.fhir.context.FhirContext

expect class CodeExtractor(fhirContext: FhirContext) {
    fun getElmCodesFromObject(`object`: Any?): List<Code>
}
