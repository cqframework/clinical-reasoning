package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.jvm.JvmField
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef

/**
 * Encodes the result of a supporting evidence expression in the way that reports of a FHIR version
 * show it. A result can be any CQL value, and those do not leave the evaluation of a member.
 */
fun interface EvidenceEncoder {

    /** @param result what CQL returned, or null if it returned nothing */
    fun encode(evidence: SupportingEvidenceDef, result: Any?): String?

    companion object {
        /** For FHIR versions whose reports have no supporting evidence. */
        @JvmField val NONE: EvidenceEncoder = EvidenceEncoder { _, _ -> null }
    }
}
