package org.opencds.cqf.fhir.cr.measure.pipeline;

import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.util.List;

/**
 * One member's results.
 *
 * @param subjectId such as {@code Patient/123}, or null for errors that belong to no member, such as a
 *     library that cannot be used
 * @param measures a result for each measure of the {@link EvaluationPlan}, in its order
 */
public record SubjectResult(@Nullable String subjectId, List<MeasureResult> measures) implements Serializable {}
