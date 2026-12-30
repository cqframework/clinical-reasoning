package org.opencds.cqf.fhir.cr.measure.common

import org.opencds.cqf.cql.engine.runtime.ClassInstance

/** What evaluation has to ask about the FHIR version that CQL's values are of. */
interface FhirModel {

    /** Whether it is a resource in this version, and not a data type or part of a resource. */
    fun isResource(value: ClassInstance): Boolean

    fun isResourceType(name: String): Boolean

    /** A resource as a report of this version contains it. */
    fun toJson(resource: ClassInstance): String

    /**
     * Whether a measure says what its populations consist of. If so, CQL that returns something
     * else is an error.
     */
    fun hasPopulationBasis(): Boolean

    /**
     * Encodes the result of a supporting evidence expression in the way that reports of the version
     * show it. A result can be any CQL value, and those are not kept.
     *
     * @param result what CQL returned, or null if it returned nothing
     * @return null if reports of the version have no supporting evidence
     */
    fun encodeEvidence(evidence: SupportingEvidenceDef, result: Any?): String?
}
