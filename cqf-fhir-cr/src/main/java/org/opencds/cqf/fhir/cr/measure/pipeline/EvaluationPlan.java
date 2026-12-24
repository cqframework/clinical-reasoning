package org.opencds.cqf.fhir.cr.measure.pipeline;

import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.util.List;
import org.opencds.cqf.fhir.cr.measure.common.CqlPlan;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode;

/**
 * What to evaluate for every member. It is made once for a run, and has all that another process
 * needs to know to take part in it, besides where to find libraries, terminology and data.
 *
 * @param evalType decides what a member's rows carry besides membership: an individual report shows
 *     evidence, and a subject list needs the members of each population
 * @param cql null if the CQL has been evaluated already
 */
public record EvaluationPlan(
        List<MeasureDef> measures,
        MeasureEvalType evalType,
        SupportingEvidenceMode evidenceMode,
        @Nullable CqlPlan cql) implements Serializable {

    public EvaluationPlan {
        measures = List.copyOf(measures);
    }

    /** For CQL results from earlier. */
    public EvaluationPlan(List<MeasureDef> measures, MeasureEvalType evalType, SupportingEvidenceMode evidenceMode) {
        this(measures, evalType, evidenceMode, null);
    }

    public EvaluationPlan(CqlPlan cql, MeasureEvalType evalType, SupportingEvidenceMode evidenceMode) {
        this(cql.definitions(), evalType, evidenceMode, cql);
    }

    boolean isIndividual() {
        return evalType == MeasureEvalType.SUBJECT || evalType == MeasureEvalType.PATIENT;
    }

    boolean listsMembers() {
        return evalType == MeasureEvalType.SUBJECTLIST || evalType == MeasureEvalType.PATIENTLIST;
    }
}
