package org.opencds.cqf.fhir.cr.measure.dstu3;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import org.hl7.fhir.dstu3.model.CodeableConcept;
import org.hl7.fhir.dstu3.model.Coding;
import org.hl7.fhir.dstu3.model.DateTimeType;
import org.hl7.fhir.dstu3.model.DomainResource;
import org.hl7.fhir.dstu3.model.Extension;
import org.hl7.fhir.dstu3.model.IdType;
import org.hl7.fhir.dstu3.model.ListResource;
import org.hl7.fhir.dstu3.model.Measure;
import org.hl7.fhir.dstu3.model.Measure.MeasureGroupComponent;
import org.hl7.fhir.dstu3.model.Measure.MeasureGroupPopulationComponent;
import org.hl7.fhir.dstu3.model.Measure.MeasureGroupStratifierComponent;
import org.hl7.fhir.dstu3.model.MeasureReport;
import org.hl7.fhir.dstu3.model.MeasureReport.MeasureReportGroupComponent;
import org.hl7.fhir.dstu3.model.MeasureReport.MeasureReportGroupPopulationComponent;
import org.hl7.fhir.dstu3.model.MeasureReport.MeasureReportGroupStratifierComponent;
import org.hl7.fhir.dstu3.model.MeasureReport.StratifierGroupPopulationComponent;
import org.hl7.fhir.dstu3.model.Observation;
import org.hl7.fhir.dstu3.model.Period;
import org.hl7.fhir.dstu3.model.Quantity;
import org.hl7.fhir.dstu3.model.Reference;
import org.hl7.fhir.dstu3.model.StringType;
import org.opencds.cqf.cql.engine.runtime.Date;
import org.opencds.cqf.cql.engine.runtime.DateTime;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.fhir.cr.measure.common.MeasureInfo;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportBuilder;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportType;
import org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Group;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Population;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Sde;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Stratifier;

public class Dstu3MeasureReportBuilder implements MeasureReportBuilder<Measure, MeasureReport> {

    protected static final String EXT_POPULATION_DESCRIPTION_URL =
            "http://hl7.org/fhir/StructureDefinition/measurereport-populationDescription";
    // DEQM STU5: R5 cross-version extension for MeasureReport.supplementalData
    protected static final String EXT_SDE_REFERENCE_URL =
            "http://hl7.org/fhir/5.0/StructureDefinition/extension-MeasureReport.supplementalData";

    protected Measure measure = null;
    protected MeasureReport report = null;
    protected HashMap<String, Reference> evaluatedResourceReferences = null;

    protected void reset() {
        this.measure = null;
        this.report = null;
        this.evaluatedResourceReferences = null;
    }

    @Override
    public MeasureReport build(
            Measure measure,
            ScoredMeasure scored,
            MeasureReportType measureReportType,
            @Nullable Interval measurementPeriod,
            @Nullable String subjectId) {
        this.reset();

        this.measure = measure;
        this.report = this.createMeasureReport(measure, measureReportType, subjectId, measurementPeriod);

        buildGroups(scored);
        processSdes(scored.sdes());

        // Only add evaluated resources to individual reports
        if (measureReportType == MeasureReportType.INDIVIDUAL) {
            ListResource references = this.createReferenceList(
                    "evaluated-resources-references",
                    getEvaluatedResourceReferences().values());
            this.report.addContained(references);
            this.report.setEvaluatedResources(new Reference("#" + references.getId()));
        }

        return this.report;
    }

    protected void buildGroups(ScoredMeasure scored) {
        if (measure.getGroup().size() != scored.groups().size()) {
            throw new IllegalArgumentException(
                    "The Measure has a different number of groups defined than the MeasureDef");
        }
        for (int i = 0; i < measure.getGroup().size(); i++) {
            MeasureGroupComponent mgc = measure.getGroup().get(i);
            String groupKey = this.getKey("group", mgc.getId(), null, i);
            buildGroup(groupKey, mgc, this.report.addGroup(), scored.groups().get(i));
        }
    }

    protected void buildGroup(
            String groupKey, MeasureGroupComponent measureGroup, MeasureReportGroupComponent reportGroup, Group group) {
        if (measureGroup.getPopulation().size() != group.populations().size()) {
            // This is not a user error:
            throw new IllegalArgumentException(
                    "The MeasureGroup has a different number of populations defined than the GroupDef");
        }
        if (measureGroup.getStratifier().size() != group.stratifiers().size()) {
            throw new IllegalArgumentException(
                    "The MeasureGroup has a different number of stratifiers defined than the GroupDef");
        }

        reportGroup.setId(measureGroup.getId());
        if (measureGroup.hasDescription()) {
            reportGroup.addExtension(
                    this.createStringExtension(EXT_POPULATION_DESCRIPTION_URL, measureGroup.getDescription()));
        }
        if (group.score() != null) {
            reportGroup.setMeasureScore(group.score());
        }

        for (int i = 0; i < measureGroup.getPopulation().size(); i++) {
            buildPopulation(
                    groupKey,
                    measureGroup.getPopulation().get(i),
                    reportGroup.addPopulation(),
                    group.populations().get(i));
        }

        for (int i = 0; i < measureGroup.getStratifier().size(); i++) {
            buildStratifier(
                    groupKey,
                    i,
                    measureGroup.getStratifier().get(i),
                    reportGroup.addStratifier(),
                    group.stratifiers().get(i),
                    measureGroup.getPopulation());
        }
    }

    protected String getKey(String prefix, String id, CodeableConcept code, Integer index) {
        if (id != null) {
            return prefix + "-" + id;
        }

        // TODO: Consider using coding.code as a fallback
        if (code != null && code.hasText()) {
            return prefix + "-" + this.escapeForFhirId(code.getText());
        }

        return prefix + "-" + Integer.toString(index + 1);
    }

    protected void buildStratifier(
            String groupKey,
            Integer stratIndex,
            MeasureGroupStratifierComponent measureStratifier,
            MeasureReportGroupStratifierComponent reportStratifier,
            Stratifier stratifier,
            List<MeasureGroupPopulationComponent> measurePopulations) {
        // NOTE: DSTU3 does not support descriptions
        reportStratifier.setId(measureStratifier.getId());
        String stratifierKey = this.getKey("stratifier", measureStratifier.getId(), null, stratIndex);

        for (var stratum : stratifier.strata()) {
            var reportStratum = reportStratifier.addStratum();
            // DSTU3 has no components, so there is at most one value
            var value = stratum.values().stream().findFirst().orElse(null);
            if (value != null) {
                reportStratum.setValue(value.display());
            }
            if (stratum.score() != null) {
                reportStratum.setMeasureScore(stratum.score());
            }
            var listKey = groupKey + "-" + stratifierKey + "-stratum-"
                    + (value == null ? "" : this.escapeForFhirId(value.key()));
            for (int i = 0; i < measurePopulations.size(); i++) {
                buildStratumPopulation(
                        listKey,
                        measurePopulations.get(i),
                        reportStratum.addPopulation(),
                        stratum.populations().get(i));
            }
        }
    }

    protected void buildStratumPopulation(
            String listKey,
            MeasureGroupPopulationComponent measurePopulation,
            StratifierGroupPopulationComponent reportPopulation,
            Population population) {
        reportPopulation.setCode(measurePopulation.getCode());
        reportPopulation.setId(measurePopulation.getId());
        reportPopulation.setCount(population.count());
        if (measurePopulation.hasDescription()) {
            reportPopulation.addExtension(
                    this.createStringExtension(EXT_POPULATION_DESCRIPTION_URL, measurePopulation.getDescription()));
        }
        reportPopulation.setPatients(addPatientList(listKey, population));
    }

    protected void buildPopulation(
            String groupKey,
            MeasureGroupPopulationComponent measurePopulation,
            MeasureReportGroupPopulationComponent reportPopulation,
            Population population) {
        reportPopulation.setCode(measurePopulation.getCode());
        reportPopulation.setId(measurePopulation.getId());
        reportPopulation.setCount(population.count());
        if (measurePopulation.hasDescription()) {
            reportPopulation.addExtension(
                    this.createStringExtension(EXT_POPULATION_DESCRIPTION_URL, measurePopulation.getDescription()));
        }
        addResourceReferences(population.def().type(), population.evaluatedReferences());
        reportPopulation.setPatients(addPatientList(groupKey, population));

        if (population.def().type() == MeasurePopulationType.MEASUREOBSERVATION) {
            buildMeasureObservations(population.def().expression(), population.observationCount());
        }
    }

    /** Contains a list of the population's patients in the report, if it is a patient list and there are any. */
    @Nullable
    private Reference addPatientList(String listKey, Population population) {
        if (this.report.getType() != MeasureReport.MeasureReportType.PATIENTLIST
                || population.subjects().isEmpty()) {
            return null;
        }
        // These lists have always had ids without a type
        ListResource patients = createReferenceList(
                "subject-list-" + listKey + "-" + population.def().type().toCode(),
                population.subjects().stream()
                        .map(subject -> new Reference(subject.substring(subject.indexOf('/') + 1)))
                        .toList());
        this.report.addContained(patients);
        return new Reference("#" + patients.getId());
    }

    protected void buildMeasureObservations(String observationName, int count) {
        for (int i = 0; i < count; i++) {
            // TODO: Do something with the result...
            Observation observation =
                    createMeasureObservation("measure-observation-" + observationName + "-" + (i + 1), observationName);
            this.report.addContained(observation);
        }
    }

    protected ListResource createList(String id) {
        ListResource list = new ListResource();
        list.setId(id);
        return list;
    }

    protected ListResource createReferenceList(String id, Collection<Reference> references) {
        ListResource referenceList = createList(id);
        for (Reference reference : references) {
            referenceList.addEntry().setItem(reference);
        }

        return referenceList;
    }

    private void addResourceReferences(MeasurePopulationType measurePopulationType, Set<String> evaluatedReferences) {
        for (var resourceId : evaluatedReferences) {
            var reference = this.getEvaluatedResourceReference(resourceId);
            var ext = createStringExtension(
                    MeasureConstants.EXT_DAVINCI_POPULATION_REFERENCE, measurePopulationType.toCode());
            addExtensionToReference(reference, ext);
        }
    }

    protected HashMap<String, Reference> getEvaluatedResourceReferences() {
        if (this.evaluatedResourceReferences == null) {
            this.evaluatedResourceReferences = new HashMap<>();
        }

        return this.evaluatedResourceReferences;
    }

    protected Reference getEvaluatedResourceReference(String id) {
        return this.getEvaluatedResourceReferences().computeIfAbsent(id, x -> new Reference(id));
    }

    protected void processSdes(List<Sde> sdes) {
        for (Sde sde : sdes) {
            String sdeId = sde.def().id();
            String sdeKey = "sde-observation-" + this.escapeForFhirId(sdeId);
            for (var value : sde.values()) {
                var id = sdeKey + "-" + this.escapeForFhirId(value.key());
                var coding = new Coding().setCode(value.display());
                DomainResource obs = this.report.getType() == MeasureReport.MeasureReportType.INDIVIDUAL
                        ? createPatientObservation(id, sdeId, coding)
                        : createPopulationObservation(id, sdeId, coding, value.count());
                report.addExtension(this.createReferenceExtension(EXT_SDE_REFERENCE_URL, "#" + obs.getId()));
                report.addContained(obs);
            }
        }
    }

    protected Period getPeriod(Interval measurementPeriod) {
        if (measurementPeriod.getStart() instanceof DateTime) {
            DateTime dtStart = (DateTime) measurementPeriod.getStart();
            DateTime dtEnd = (DateTime) measurementPeriod.getEnd();

            return new Period().setStart(dtStart.toJavaDate()).setEnd(dtEnd.toJavaDate());

        } else if (measurementPeriod.getStart() instanceof Date) {
            Date dStart = (Date) measurementPeriod.getStart();
            Date dEnd = (Date) measurementPeriod.getEnd();
            return new Period()
                    .setStartElement(new DateTimeType(dStart.toStringInner()))
                    .setEndElement(new DateTimeType(dEnd.toStringInner()));
        } else {
            throw new InvalidRequestException(
                    "Measurement period should be an interval of CQL DateTime or Date: " + measurementPeriod);
        }
    }

    protected MeasureReport createMeasureReport(
            Measure measure, MeasureReportType type, @Nullable String subjectId, @Nullable Interval measurementPeriod) {
        MeasureReport report = new MeasureReport();
        report.setStatus(MeasureReport.MeasureReportStatus.fromCode("complete"));
        report.setType(org.hl7.fhir.dstu3.model.MeasureReport.MeasureReportType.fromCode(type.toCode()));

        if (type == MeasureReportType.INDIVIDUAL && subjectId != null) {
            report.setPatient(new Reference(subjectId));
        }

        if (measurementPeriod != null) {
            report.setPeriod(getPeriod(measurementPeriod));
        }

        report.setMeasure(new Reference(measure.getId()));
        report.setDate(new java.util.Date());
        report.setImplicitRules(measure.getImplicitRules());
        report.setLanguage(measure.getLanguage());

        if (measure.hasDescription()) {
            report.addExtension(this.createStringExtension(EXT_POPULATION_DESCRIPTION_URL, measure.getDescription()));
        }

        // TODO: Allow a way to pass in or set a default reporter
        // report.setReporter(value)

        return report;
    }

    protected Extension createStringExtension(String url, String value) {
        Extension ext = new Extension().setUrl(url);
        ext.setValue(new StringType(value));
        return ext;
    }

    protected Extension createReferenceExtension(String url, String reference) {
        Extension ext = new Extension().setUrl(url);
        ext.setValue(new Reference(reference));

        return ext;
    }

    protected void addExtensionToReference(Reference reference, Extension extension) {
        List<Extension> extensions = reference.getExtensionsByUrl(extension.getUrl());
        for (Extension e : extensions) {
            if (e.getValue().equalsShallow(extension.getValue())) {
                return;
            }
        }

        reference.addExtension(extension);
    }

    protected Extension createMeasureInfoExtension(MeasureInfo measureInfo) {

        Extension extExtMeasure =
                new Extension().setUrl(MeasureInfo.MEASURE).setValue(new IdType(measureInfo.getMeasure()));

        Extension extExtPop = new Extension()
                .setUrl(MeasureInfo.POPULATION_ID)
                .setValue(new StringType(measureInfo.getPopulationId()));

        Extension obsExtension = new Extension().setUrl(MeasureInfo.EXT_URL);
        obsExtension.addExtension(extExtMeasure);
        obsExtension.addExtension(extExtPop);

        return obsExtension;
    }

    protected DomainResource createPopulationObservation(
            String id, String populationId, Coding valueCoding, Long sdeAccumulatorValue) {

        Observation obs = createObservation(id, populationId);

        CodeableConcept obsCodeableConcept = new CodeableConcept();
        obsCodeableConcept.setCoding(Collections.singletonList(valueCoding));

        obs.setCode(obsCodeableConcept);
        obs.setValue(new Quantity().setValue(sdeAccumulatorValue));

        return obs;
    }

    protected DomainResource createPatientObservation(String id, String populationId, Coding valueCoding) {

        Observation obs = createObservation(id, populationId);

        CodeableConcept codeCodeableConcept = new CodeableConcept().setText(populationId);
        obs.setCode(codeCodeableConcept);

        CodeableConcept valueCodeableConcept = new CodeableConcept();
        valueCodeableConcept.setCoding(Collections.singletonList(valueCoding));
        obs.setValue(valueCodeableConcept);
        return obs;
    }

    protected Observation createObservation(String id, String populationId) {
        MeasureInfo measureInfo = new MeasureInfo()
                .withMeasure(
                        this.measure.hasUrl()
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

    protected Observation createMeasureObservation(String id, String observationName) {
        Observation obs = this.createObservation(id, observationName);
        CodeableConcept cc = new CodeableConcept();
        cc.setText(observationName);
        obs.setCode(cc);
        return obs;
    }

    protected String escapeForFhirId(String value) {
        if (value == null) {
            return null;
        }

        return value.toLowerCase().trim().replace(" ", "-").replace("_", "-");
    }
}
