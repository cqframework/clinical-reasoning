package org.opencds.cqf.fhir.cr.measure.core.r4.utils;

import jakarta.annotation.Nullable;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DecimalType;
import org.hl7.fhir.r4.model.Element;
import org.hl7.fhir.r4.model.MeasureReport.MeasureReportGroupComponent;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.Type;
import org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants;
import org.opencds.cqf.fhir.cr.measure.constant.MeasureReportConstants;
import org.opencds.cqf.fhir.cr.measure.core.ContinuousVariableObservationAggregateMethod;
import org.opencds.cqf.fhir.cr.measure.core.GroupDef;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Population;

/**
 * Utility class for extracting data from R4 FHIR MeasureReport resources.
 *
 * <p>This class provides static helper methods for working with MeasureReport resources, including:
 * <ul>
 *   <li>Extracting population counts from groups and stratifiers</li>
 *   <li>Extracting population types</li>
 *   <li>Matching stratum values</li>
 * </ul>
 *
 * <p>All methods are static and designed to be reusable across different measure evaluation contexts.
 */
public class R4MeasureReportUtils {

    private R4MeasureReportUtils() {
        // Utility class
    }

    public static void addExtensionImprovementNotation(MeasureReportGroupComponent reportGroup, GroupDef groupDef) {
        // if already set on Measure, don't set on groups too
        if (groupDef.isGroupImprovementNotation()) {
            if (groupDef.isIncreaseImprovementNotation()) {
                reportGroup.addExtension(
                        MeasureReportConstants.MEASUREREPORT_IMPROVEMENT_NOTATION_EXTENSION,
                        new CodeableConcept(new Coding(
                                MeasureReportConstants.MEASUREREPORT_IMPROVEMENT_NOTATION_SYSTEM,
                                MeasureReportConstants.IMPROVEMENT_NOTATION_SYSTEM_INCREASE,
                                MeasureReportConstants.IMPROVEMENT_NOTATION_SYSTEM_INCREASE_DISPLAY)));
            } else {
                reportGroup.addExtension(
                        MeasureReportConstants.MEASUREREPORT_IMPROVEMENT_NOTATION_EXTENSION,
                        new CodeableConcept(new Coding(
                                MeasureReportConstants.MEASUREREPORT_IMPROVEMENT_NOTATION_SYSTEM,
                                MeasureReportConstants.IMPROVEMENT_NOTATION_SYSTEM_DECREASE,
                                MeasureReportConstants.IMPROVEMENT_NOTATION_SYSTEM_DECREASE_DISPLAY)));
            }
        }
    }

    /**
     * We need to capture all 3 data points, for a population of the group and of a stratum alike:
     * <ul>
     *     <li>aggregation method: Downstream clients need this to combine scores among reports</li>
     *     <li>aggregate result: Numeric value needed for downstream clients to combine scores</li>
     *     <li>criteriaReference: Downstream clients need this to associate MEASUREOBSERVATION
     *     populations with NUMERATOR and DENOMINATOR populations to calculate RCV scores</li>
     * </ul>
     */
    public static void addAggregationResultMethodAndCriteriaRef(Element reportPopulation, Population population) {
        addAggregationResultMethodAndCriteriaRefInner(
                reportPopulation,
                population.def().getAggregateMethod(),
                population.observationTotal(),
                population.def().getCriteriaReference());
    }

    private static void addAggregationResultMethodAndCriteriaRefInner(
            Element element,
            @Nullable ContinuousVariableObservationAggregateMethod aggregateMethod,
            @Nullable Double aggregationResult,
            @Nullable String criteriaReference) {

        // We always copy the criteriaReference, even if there are no results
        if (criteriaReference != null) {
            addCriteriaReferenceInner(element, criteriaReference);
        }

        if (aggregateMethod != null
                && ContinuousVariableObservationAggregateMethod.N_A != aggregateMethod
                && aggregationResult != null) {

            addAggregateMethodInner(element, aggregateMethod);
            addAggregationResultInner(element, aggregationResult);
        }
    }

    private static void addAggregateMethodInner(
            Element element, ContinuousVariableObservationAggregateMethod aggregateMethod) {

        addExtensionValueInner(
                element, MeasureConstants.EXT_CQFM_AGGREGATE_METHOD_URL, new StringType(aggregateMethod.getText()));
    }

    private static void addAggregationResultInner(Element element, double aggregationResult) {

        addExtensionValueInner(
                element, MeasureConstants.EXT_AGGREGATION_METHOD_RESULT, new DecimalType(aggregationResult));
    }

    private static void addCriteriaReferenceInner(Element element, String criteriaReference) {

        addExtensionValueInner(
                element, MeasureConstants.EXT_CQFM_CRITERIA_REFERENCE, new StringType(criteriaReference));
    }

    private static void addExtensionValueInner(Element element, String extensionUrl, Type extensionValue) {

        if (element.hasExtension(extensionUrl)) {
            element.getExtensionByUrl(extensionUrl).setValue(extensionValue);
        } else {
            element.addExtension(extensionUrl, extensionValue);
        }
    }
}
