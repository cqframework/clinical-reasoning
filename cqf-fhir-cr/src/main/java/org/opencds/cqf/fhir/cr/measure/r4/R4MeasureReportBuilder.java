package org.opencds.cqf.fhir.cr.measure.r4;

import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DATEOFCOMPLIANCE;
import static org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants.CQFM_CARE_GAP_DATE_OF_COMPLIANCE_EXT_URL;
import static org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants.EXT_SDE_REFERENCE_URL;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.server.exceptions.InternalErrorException;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.apache.commons.lang3.StringUtils;
import org.hl7.fhir.r4.model.CanonicalType;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DomainResource;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.IntegerType;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.Measure.MeasureGroupComponent;
import org.hl7.fhir.r4.model.Measure.MeasureGroupPopulationComponent;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.MeasureReport.MeasureReportGroupComponent;
import org.hl7.fhir.r4.model.MeasureReport.MeasureReportGroupPopulationComponent;
import org.hl7.fhir.r4.model.MeasureReport.MeasureReportStatus;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Period;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.ResourceType;
import org.hl7.fhir.r4.model.StringType;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.fhir.cr.measure.common.CodeDef;
import org.opencds.cqf.fhir.cr.measure.common.ConceptDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureInfo;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportBuilder;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportType;
import org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Group;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Population;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Sde;
import org.opencds.cqf.fhir.cr.measure.r4.utils.R4DateHelper;
import org.opencds.cqf.fhir.cr.measure.r4.utils.R4MeasureReportUtils;

public class R4MeasureReportBuilder implements MeasureReportBuilder<Measure, MeasureReport> {

    @Override
    public MeasureReport build(
            Measure measure,
            ScoredMeasure scored,
            MeasureReportType measureReportType,
            @Nullable Interval measurementPeriod,
            @Nullable String subjectId) {

        var report = this.createMeasureReport(measure, scored, measureReportType, subjectId, measurementPeriod);
        var bc = new R4MeasureReportBuilderContext(measure, scored, report);

        buildGroups(bc);
        scored.sdes().forEach(sde -> buildSDE(bc, sde));

        // Only individual reports have these
        if (bc.isIndividual()) {
            bc.evaluatedResourceReferences().values().forEach(report::addEvaluatedResource);
        }
        for (Reference reference : bc.supplementalDataReferences().values()) {
            report.addExtension(EXT_SDE_REFERENCE_URL, reference);
        }
        scored.undeclaredEvidence().values().stream()
                .map(R4SupportingEvidenceExtension::decode)
                .forEach(report::addExtension);

        bc.addOperationOutcomes();
        bc.contained().values().forEach(report::addContained);
        setReportStatus(bc);
        return report;
    }

    private void setReportStatus(R4MeasureReportBuilderContext bc) {
        if (bc.report().hasContained()
                && bc.report().getContained().stream()
                        .anyMatch(t -> t.getResourceType().equals(ResourceType.OperationOutcome))) {
            // Measure Reports that have encountered an error during evaluation will be set to status 'Error'
            bc.report().setStatus(MeasureReportStatus.ERROR);
        }
    }

    private void buildGroups(R4MeasureReportBuilderContext bc) {
        var measure = bc.measure();
        var groups = bc.scored().groups();
        if (measure.getGroup().size() != groups.size()) {
            throw new InternalErrorException(
                    "The Measure has a different number of groups defined than the MeasureDef for Measure: "
                            + measure.getUrl());
        }
        for (int i = 0; i < groups.size(); i++) {
            buildGroup(bc, measure.getGroup().get(i), bc.report().addGroup(), groups.get(i));
        }
    }

    private void buildGroup(
            R4MeasureReportBuilderContext bc,
            MeasureGroupComponent measureGroup,
            MeasureReportGroupComponent reportGroup,
            Group group) {

        // The measure has the date of compliance as an extension rather than a population
        var dateOfCompliance = group.population(DATEOFCOMPLIANCE);
        if (measureGroup.getPopulation().size() != group.populations().size() - (dateOfCompliance == null ? 0 : 1)) {
            throw new InvalidRequestException(
                    "The MeasureGroup has a different number of populations defined than the GroupDef for Measure: "
                            + bc.measure().getUrl());
        }
        if (measureGroup.getStratifier().size() != group.stratifiers().size()) {
            throw new InvalidRequestException(
                    "The MeasureGroup has a different number of stratifiers defined than the GroupDef for Measure: "
                            + bc.measure().getUrl());
        }

        reportGroup.setCode(measureGroup.getCode());
        reportGroup.setId(measureGroup.getId());
        addMeasureDescription(reportGroup, measureGroup);
        R4MeasureReportUtils.addExtensionImprovementNotation(reportGroup, group.def());
        if (group.score() != null) {
            reportGroup.getMeasureScore().setValue(group.score());
        }

        for (var measurePopulation : measureGroup.getPopulation()) {
            // A group can have several populations of a type, so they are matched by id
            buildPopulation(
                    bc,
                    measurePopulation,
                    reportGroup.addPopulation(),
                    bc.find(group.populations(), measurePopulation));
        }

        if (dateOfCompliance != null && dateOfCompliance.complianceDates() != null) {
            var dates = dateOfCompliance.complianceDates();
            reportGroup.addExtension(
                    CQFM_CARE_GAP_DATE_OF_COMPLIANCE_EXT_URL,
                    new Period().setStart(dates.start()).setEnd(dates.end()));
        }

        for (int i = 0; i < group.stratifiers().size(); i++) {
            R4StratifierBuilder.buildStratifier(
                    bc,
                    measureGroup,
                    measureGroup.getStratifier().get(i),
                    reportGroup.addStratifier(),
                    group.stratifiers().get(i));
        }
    }

    private void addMeasureDescription(MeasureReportGroupComponent reportGroup, MeasureGroupComponent measureGroup) {
        if (measureGroup.hasDescription()) {
            reportGroup.addExtension(
                    MeasureConstants.EXT_POPULATION_DESCRIPTION_URL, new StringType(measureGroup.getDescription()));
        }
    }

    private void buildPopulation(
            R4MeasureReportBuilderContext bc,
            MeasureGroupPopulationComponent measurePopulation,
            MeasureReportGroupPopulationComponent reportPopulation,
            Population population) {

        reportPopulation.setCode(measurePopulation.getCode());
        reportPopulation.setId(measurePopulation.getId());
        reportPopulation.setCount(population.count());

        population.evidence().stream()
                .filter(Objects::nonNull)
                .map(R4SupportingEvidenceExtension::decode)
                .forEach(reportPopulation::addExtension);

        if (measurePopulation.hasDescription()) {
            reportPopulation.addExtension(
                    MeasureConstants.EXT_POPULATION_DESCRIPTION_URL,
                    new StringType(measurePopulation.getDescription()));
        }
        R4MeasureReportUtils.addAggregationResultMethodAndCriteriaRef(reportPopulation, population);

        population
                .evaluatedReferences()
                .forEach(reference -> bc.addCriteriaExtensionToEvaluatedResource(
                        reference, population.def().id()));

        var members =
                population.def().isBooleanBasis() ? population.subjects() : new LinkedHashSet<>(population.resources());
        if (bc.isSubjectList() && !members.isEmpty()) {
            reportPopulation.setSubjectResults(bc.addContainedList(members));
        }
    }

    // This processes the SDEs for a given report.
    // Case 1: individual - primitive types (ints, codes, etc)
    // convert to observation, add observation as contained, add sde reference with
    // criteria reference extension
    // Case 2: individual - resource types
    // add sde reference with criteria reference extension for each resource
    // if not an evaluated resource, add to contained
    // Case 3: population - primitive types, non aggregatable
    // convert to observation, add observation as contained, add sde reference with
    // criteria reference extension,
    // Case 4: population - primitive type, aggregatable
    // aggregate by value, convert to observation, add observation as contained, sum
    // the
    // sde reference with criteria reference extension
    // Case 5: population - resource types
    // add sde reference with criteria reference extension for each resource
    // if not an evaluated resource, add to contained
    private void buildSDE(R4MeasureReportBuilderContext bc, Sde sde) {
        var def = sde.def();
        sde.evaluatedReferences().forEach(ref -> bc.addCriteriaExtensionToEvaluatedResource(ref, def.id()));

        CodeableConcept concept = conceptDefToConcept(def.code());
        for (var value : sde.values()) {
            var resource = value.resource();
            if (resource == null) {
                var id = UUID.randomUUID().toString();
                var coding = new Coding().setCode(value.display());
                bc.addContainedSupplementalData(
                        bc.isIndividual()
                                ? createPatientObservation(bc, id, def.id(), coding, concept)
                                : createPopulationObservation(bc, id, def.id(), coding, value.count(), concept),
                        def);
            } else if (resource.json() == null) {
                bc.addSupplementalData(resource.reference(), def);
            } else {
                var contained =
                        (Resource) FhirContext.forR4Cached().newJsonParser().parseResource(resource.json());
                // The parser adds the type, which contained resources do not have in their id
                contained.setId(contained.getIdElement().getIdPart());
                bc.addContainedSupplementalData(contained, def);
            }
        }
    }

    private CodeableConcept conceptDefToConcept(ConceptDef c) {
        var cc = new CodeableConcept().setText(c.text());
        for (var cd : c.codes()) {
            cc.addCoding(codeDefToCoding(cd));
        }

        return cc;
    }

    private Coding codeDefToCoding(CodeDef c) {
        var cd = new Coding();
        cd.setSystem(c.system());
        cd.setCode(c.code());
        cd.setVersion(c.version());
        cd.setDisplay(c.display());

        return cd;
    }

    private MeasureReport createMeasureReport(
            Measure measure,
            ScoredMeasure scored,
            MeasureReportType type,
            @Nullable String subjectId,
            Interval measurementPeriod) {
        MeasureReport report = new MeasureReport();
        report.setStatus(MeasureReport.MeasureReportStatus.COMPLETE);
        report.setType(org.hl7.fhir.r4.model.MeasureReport.MeasureReportType.fromCode(type.toCode()));

        if (type == MeasureReportType.INDIVIDUAL && subjectId != null) {
            report.setSubject(new Reference(subjectId));
        }
        var helper = new R4DateHelper();
        if (measurementPeriod != null) {
            report.setPeriod(helper.buildMeasurementPeriod((measurementPeriod)));
        }

        report.setMeasure(getMeasure(measure));
        report.setDate(new java.util.Date());
        report.setImplicitRules(measure.getImplicitRules());
        if (scored.groups().isEmpty() || !scored.groups().get(0).def().isGroupImprovementNotation()) {
            // if true, all group components have the same improvement Notation
            report.setImprovementNotation(measure.getImprovementNotation());
        }
        report.setLanguage(measure.getLanguage());

        if (measure.hasDescription()) {
            report.addExtension(
                    MeasureConstants.EXT_POPULATION_DESCRIPTION_URL, new StringType(measure.getDescription()));
        }

        return report;
    }

    private Extension createMeasureInfoExtension(MeasureInfo measureInfo) {

        Extension extExtMeasure =
                new Extension().setUrl(MeasureInfo.MEASURE).setValue(new CanonicalType(measureInfo.getMeasure()));

        Extension obsExtension = new Extension().setUrl(MeasureInfo.EXT_URL);
        obsExtension.addExtension(extExtMeasure);

        return obsExtension;
    }

    private String getMeasure(Measure measure) {
        if (StringUtils.isNotBlank(measure.getUrl()) && !measure.getUrl().contains("|") && measure.hasVersion()) {
            return measure.getUrl() + "|" + measure.getVersion();
        }
        return measure.getUrl();
    }

    private Coding supplementalDataCoding;

    private Coding geSupplementalDataCoding() {
        if (supplementalDataCoding == null) {
            supplementalDataCoding = new Coding()
                    .setCode("supplemental-data")
                    .setSystem("http://terminology.hl7.org/CodeSystem/measure-data-usage");
        }
        return supplementalDataCoding;
    }

    private CodeableConcept getMeasureUsageConcept(CodeableConcept originalConcept) {
        CodeableConcept measureUsageConcept = new CodeableConcept();
        List<Coding> list = new ArrayList<>();
        list.add(geSupplementalDataCoding());
        measureUsageConcept.setCoding(list);

        if (originalConcept != null) {
            if (originalConcept.hasText() && StringUtils.isNotBlank(originalConcept.getText())) {
                measureUsageConcept.setText(originalConcept.getText());
            }
            if (originalConcept.hasCoding()) {
                measureUsageConcept.getCoding().add(originalConcept.getCodingFirstRep());
            }
        }
        return measureUsageConcept;
    }

    private DomainResource createPopulationObservation(
            R4MeasureReportBuilderContext bc,
            String id,
            String populationId,
            Coding valueCoding,
            Long sdeAccumulatorValue,
            CodeableConcept originalConcept) {

        Observation obs = createObservation(bc, id, populationId);

        CodeableConcept obsCodeableConcept = new CodeableConcept();
        List<Coding> list = new ArrayList<>();
        list.add(valueCoding);
        if (originalConcept != null && originalConcept.hasCoding()) {
            list.add(originalConcept.getCodingFirstRep());
        }
        obsCodeableConcept.setCoding(list);

        obs.setCode(obsCodeableConcept);
        obs.setValue(new IntegerType(sdeAccumulatorValue));

        return obs;
    }

    private DomainResource createPatientObservation(
            R4MeasureReportBuilderContext bc,
            String id,
            String populationId,
            Coding valueCoding,
            CodeableConcept originalConcept) {

        Observation obs = createObservation(bc, id, populationId);

        obs.setCode(getMeasureUsageConcept(originalConcept));

        CodeableConcept valueCodeableConcept = new CodeableConcept();
        valueCodeableConcept.setCoding(Collections.singletonList(valueCoding));
        obs.setValue(valueCodeableConcept);
        return obs;
    }

    private Observation createObservation(R4MeasureReportBuilderContext bc, String id, String populationId) {
        var measure = bc.measure();
        MeasureInfo measureInfo = new MeasureInfo()
                .withMeasure(
                        measure.hasUrl()
                                ? measure.getUrl()
                                : (measure.hasId()
                                        ? MeasureInfo.MEASURE_PREFIX
                                                + measure.getIdElement().getIdPart()
                                        : ""))
                .withPopulationId(populationId);

        Observation obs = new Observation();
        obs.setStatus(Observation.ObservationStatus.FINAL);
        obs.setId(id);
        obs.addExtension(createMeasureInfoExtension(measureInfo));

        return obs;
    }
}
