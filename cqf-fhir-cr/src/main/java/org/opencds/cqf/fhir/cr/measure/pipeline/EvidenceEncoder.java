package org.opencds.cqf.fhir.cr.measure.pipeline;

import jakarta.annotation.Nullable;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef;

/**
 * Encodes the result of a supporting evidence expression in the way that reports of a FHIR version
 * show it. A result can be any CQL value, and those do not leave the evaluation of a member.
 */
@FunctionalInterface
public interface EvidenceEncoder {

    /** For FHIR versions whose reports have no supporting evidence. */
    EvidenceEncoder NONE = (evidence, result) -> null;

    /** @param result what CQL returned, or null if it returned nothing */
    @Nullable
    String encode(SupportingEvidenceDef evidence, @Nullable Object result);
}
