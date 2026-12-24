package org.opencds.cqf.fhir.cr.measure.common;

import ca.uhn.fhir.context.FhirContext;
import jakarta.annotation.Nullable;

/** What evaluation has to ask about the FHIR version that measures and CQL's values are of. */
public interface FhirModel {

    FhirContext context();

    default boolean isResourceType(String name) {
        return context().getResourceTypes().contains(name);
    }

    /**
     * Whether a measure says what its populations consist of. If so, CQL that returns something else is
     * an error.
     */
    boolean hasPopulationBasis();

    /**
     * Encodes the result of a supporting evidence expression in the way that reports of the version show
     * it. A result can be any CQL value, and those are not kept.
     *
     * @param result what CQL returned, or null if it returned nothing
     * @return null if reports of the version have no supporting evidence
     */
    @Nullable
    String encodeEvidence(SupportingEvidenceDef evidence, @Nullable Object result);
}
