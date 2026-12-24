package org.opencds.cqf.fhir.cr.measure.common;

import java.util.List;

/**
 * What CQL returned for one subject. It holds CQL values and can call functions, so it is only of use
 * while the subject is being evaluated.
 *
 * @param subjectId a reference to a resource of any type, such as {@code Patient/123} or
 *     {@code Encounter/1}. The type is the context that CQL is evaluated in.
 * @param measures for each measure of the plan, in its order
 */
public record SubjectCql(String subjectId, List<MeasureCql> measures) {

    public SubjectCql {
        measures = List.copyOf(measures);
    }
}
