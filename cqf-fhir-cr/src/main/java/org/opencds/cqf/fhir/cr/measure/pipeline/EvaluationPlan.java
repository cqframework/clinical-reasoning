package org.opencds.cqf.fhir.cr.measure.pipeline;

import java.io.Serializable;
import java.util.List;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MembershipRules;

/** What to evaluate for every member. */
public record EvaluationPlan(List<MeasureDefinition> measures, MembershipRules rules) implements Serializable {

    public EvaluationPlan {
        measures = List.copyOf(measures);
    }

    public static EvaluationPlan of(List<MeasureDef> measures, MembershipRules rules) {
        return new EvaluationPlan(measures.stream().map(MeasureDefinition::of).toList(), rules);
    }
}
