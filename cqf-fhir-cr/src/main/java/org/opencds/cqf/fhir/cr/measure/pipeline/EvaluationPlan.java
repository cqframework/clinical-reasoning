package org.opencds.cqf.fhir.cr.measure.pipeline;

import java.io.Serializable;
import java.util.List;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode;

/**
 * What to evaluate for every member. It is made once for a run.
 *
 * @param evalType decides what a member's rows carry besides membership: an individual report shows
 *     evidence, and a subject list needs the members of each population
 */
public record EvaluationPlan(List<MeasureDef> measures, MeasureEvalType evalType, SupportingEvidenceMode evidenceMode)
        implements Serializable {

    public EvaluationPlan {
        measures = List.copyOf(measures);
    }

    boolean isIndividual() {
        return evalType == MeasureEvalType.SUBJECT || evalType == MeasureEvalType.PATIENT;
    }

    boolean listsMembers() {
        return evalType == MeasureEvalType.SUBJECTLIST || evalType == MeasureEvalType.PATIENTLIST;
    }
}
