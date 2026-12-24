package org.opencds.cqf.fhir.cr.measure.common

import org.opencds.cqf.cql.engine.runtime.ClassInstance

/** What the pipeline has to ask about the FHIR version that CQL's values are of. */
interface FhirModel {

    /** Whether it is a resource in this version, and not a data type or part of a resource. */
    fun isResource(value: ClassInstance): Boolean

    /** A resource as a report of this version contains it. */
    fun toJson(resource: ClassInstance): String
}
