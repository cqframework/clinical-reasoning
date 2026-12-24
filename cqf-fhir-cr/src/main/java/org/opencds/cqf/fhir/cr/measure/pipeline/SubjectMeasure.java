package org.opencds.cqf.fhir.cr.measure.pipeline;

import org.apache.commons.lang3.StringUtils;
import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;

/** The subject and measure that are being evaluated, and what has come of them so far. */
record SubjectMeasure(String subjectId, MeasureDef measure, CqlEvaluationResult results, SubjectErrors errors) {

    /** Such as {@code Patient}, which is also the context that CQL was evaluated in. */
    String subjectType() {
        return StringUtils.substringBefore(subjectId, "/");
    }
}
