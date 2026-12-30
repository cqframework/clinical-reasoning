package org.opencds.cqf.fhir.cr.measure.common

import kotlin.test.Test
import kotlin.test.assertEquals

class EvaluationResultFormatterTest {

    @Test
    fun resourcesAreShownAsReferences() {
        assertEquals("Encounter/1", EvaluationResultFormatter.printValue(encounter("1")))
        assertEquals("null", EvaluationResultFormatter.printValue(null))
    }
}
