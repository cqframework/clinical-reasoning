package org.opencds.cqf.fhir.cr.measure.r4;

import jakarta.annotation.Nullable;
import java.math.BigDecimal;
import org.hl7.fhir.r4.model.MeasureReport;
import org.opencds.cqf.fhir.cr.measure.common.ComponentDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;

/**
 * The evaluated result of a single composite component.
 *
 * <p>Produced by {@link R4CompositeMeasureEvaluator} during composite orchestration: the referenced
 * component measure is resolved and evaluated over the composite's subjects, and the selected
 * group's summary score is captured here together with the composite's {@link ComponentDef} (which
 * carries the weight, score range, and group id needed to combine component scores).
 *
 * @param component the composite's declaration of this component (canonical, group id, weight, score range)
 * @param componentDef the built definition of the resolved component measure (scoring, improvement notation)
 * @param report the evaluated summary {@link MeasureReport} for the component measure
 * @param score the selected group's measure score, or null when the group produced no score
 */
public record ComponentEvaluation(
        ComponentDef component,
        MeasureDef componentDef,
        MeasureReport report,
        @Nullable BigDecimal score) {}
