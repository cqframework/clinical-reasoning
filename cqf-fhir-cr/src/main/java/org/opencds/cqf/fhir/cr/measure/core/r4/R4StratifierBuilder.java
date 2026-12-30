package org.opencds.cqf.fhir.cr.measure.core.r4;

import java.util.Comparator;
import java.util.List;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Measure.MeasureGroupComponent;
import org.hl7.fhir.r4.model.Measure.MeasureGroupStratifierComponent;
import org.hl7.fhir.r4.model.MeasureReport.MeasureReportGroupStratifierComponent;
import org.hl7.fhir.r4.model.MeasureReport.StratifierGroupComponent;
import org.hl7.fhir.r4.model.MeasureReport.StratifierGroupComponentComponent;
import org.hl7.fhir.r4.model.MeasureReport.StratifierGroupPopulationComponent;
import org.hl7.fhir.r4.model.StringType;
import org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants;
import org.opencds.cqf.fhir.cr.measure.core.StratifierComponentDef;
import org.opencds.cqf.fhir.cr.measure.core.StratifierDef;
import org.opencds.cqf.fhir.cr.measure.core.r4.utils.R4MeasureReportUtils;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.StratumValue;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Population;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Stratifier;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Stratum;

/** The part of {@link R4MeasureReportBuilder} that writes stratifiers. */
class R4StratifierBuilder {

    private R4StratifierBuilder() {}

    static void buildStratifier(
            R4MeasureReportBuilderContext bc,
            MeasureGroupComponent measureGroup,
            MeasureGroupStratifierComponent measureStratifier,
            MeasureReportGroupStratifierComponent reportStratifier,
            Stratifier stratifier) {
        reportStratifier.setCode(List.of(codeOf(stratifier.def(), measureStratifier)));
        reportStratifier.setId(measureStratifier.getId());
        if (measureStratifier.hasDescription()) {
            reportStratifier.addExtension(
                    MeasureConstants.EXT_POPULATION_DESCRIPTION_URL,
                    new StringType(measureStratifier.getDescription()));
        }
        for (var stratum : stratifier.strata()) {
            buildStratum(bc, measureGroup, stratifier.def(), stratum, reportStratifier.addStratum());
        }
    }

    private static CodeableConcept codeOf(StratifierDef stratifier, MeasureGroupStratifierComponent measureStratifier) {
        var criteria = measureStratifier.getCriteria();
        return stratifier.isCriteriaStratifier() && "text/cql.identifier".equals(criteria.getLanguage())
                ? new CodeableConcept().setText(criteria.getExpression())
                : measureStratifier.getCode();
    }

    private static void buildStratum(
            R4MeasureReportBuilderContext bc,
            MeasureGroupComponent measureGroup,
            StratifierDef stratifier,
            Stratum stratum,
            StratifierGroupComponent reportStratum) {
        stratum.values().stream()
                .sorted(Comparator.comparingInt(StratumValue::component))
                .map(value -> stratumComponent(stratifier.components().get(value.component()), value))
                .forEach(reportStratum::addComponent);
        if (stratum.score() != null) {
            reportStratum.getMeasureScore().setValue(stratum.score());
        }
        for (var measurePopulation : measureGroup.getPopulation()) {
            var population = bc.find(stratum.populations(), measurePopulation);
            var reportPopulation = reportStratum
                    .addPopulation()
                    .setCode(measurePopulation.getCode())
                    .setCount(population.count());
            reportPopulation.setId(measurePopulation.getId());
            if (measurePopulation.hasDescription()) {
                reportPopulation.addExtension(
                        MeasureConstants.EXT_POPULATION_DESCRIPTION_URL,
                        new StringType(measurePopulation.getDescription()));
            }
            addMembers(bc, population, reportPopulation);
            R4MeasureReportUtils.addAggregationResultMethodAndCriteriaRef(reportPopulation, population);
        }
    }

    private static StratifierGroupComponentComponent stratumComponent(
            StratifierComponentDef component, StratumValue value) {
        var reportComponent = new StratifierGroupComponentComponent();
        reportComponent.setId(component.id());
        reportComponent.setValue(new CodeableConcept().setText(value.display()));
        if (component.code() != null) {
            reportComponent.setCode(
                    new CodeableConcept().setText(component.code().text()));
        }
        return reportComponent;
    }

    private static void addMembers(
            R4MeasureReportBuilderContext bc,
            Population population,
            StratifierGroupPopulationComponent reportPopulation) {
        var members = population.def().isBooleanBasis() ? population.subjects() : population.resources();
        if (bc.isSubjectList() && !members.isEmpty()) {
            reportPopulation.setSubjectResults(bc.addContainedList(members));
        }
    }
}
