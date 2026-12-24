package org.opencds.cqf.fhir.cr.measure.pipeline;

import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.SortedMap;

/**
 * What only individual reports show: why a subject is in each population. It is kept apart from the
 * membership rows, which are the same for every kind of report.
 *
 * @param groups by group and then population, in the order of the measure's definition
 * @param sdeReferences the resources that each supplemental data element used
 * @param expressions encoded results of expressions that the measure does not declare, by name
 */
public record IndividualDetails(
        List<List<PopulationDetails>> groups, List<Set<String>> sdeReferences, SortedMap<String, String> expressions)
        implements Serializable {

    /**
     * @param evaluatedReferences the resources that the criteria used
     * @param evidence the results of the population's supporting evidence, in its order, each encoded
     *     by an {@link org.opencds.cqf.fhir.cr.measure.common.FhirModel}
     */
    public record PopulationDetails(
            Set<String> evaluatedReferences,
            List<String> evidence,
            @Nullable ComplianceDates complianceDates) implements Serializable {}

    public record ComplianceDates(Date start, Date end) implements Serializable {}
}
