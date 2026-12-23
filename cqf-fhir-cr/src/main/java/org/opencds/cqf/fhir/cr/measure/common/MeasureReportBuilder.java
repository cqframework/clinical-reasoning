package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure;

/**
 * Writes a scored measure as the report of a FHIR version. This is the way out of the version-neutral
 * model, as {@link MeasureDefBuilder} is the way in, so it only maps: whatever is counted, compared or
 * scored belongs before it.
 */
public interface MeasureReportBuilder<MeasureT, MeasureReportT> {

    /** @param subjectId who an individual report is about, or null */
    MeasureReportT build(
            MeasureT measure,
            ScoredMeasure scored,
            MeasureReportType measureReportType,
            @Nullable Interval measurementPeriod,
            @Nullable String subjectId);
}
