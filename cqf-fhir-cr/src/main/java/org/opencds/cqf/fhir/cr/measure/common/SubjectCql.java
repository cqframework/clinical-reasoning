package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.util.List;

/**
 * What CQL returned for one subject. It holds CQL values and can call functions, so it is only of use
 * during the subject's turn.
 *
 * @param subjectId a reference to a resource of any type, such as {@code Patient/123} or
 *     {@code Encounter/1}. The type is the context that CQL is evaluated in. Null for errors that belong
 *     to no subject, such as a library that cannot be used.
 * @param measures for each measure of the plan, in its order
 */
public record SubjectCql(@Nullable String subjectId, List<MeasureCql> measures) {

    public SubjectCql {
        measures = List.copyOf(measures);
    }
}
