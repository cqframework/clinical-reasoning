package org.opencds.cqf.fhir.cr.measure.core.r4;

import static org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants.EXT_CRITERIA_REFERENCE_URL;
import static org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants.EXT_POPULATION_DESCRIPTION_URL;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.apache.commons.lang3.StringUtils;
import org.hl7.fhir.r4.model.Element;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.ListResource;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.Measure.MeasureGroupPopulationComponent;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.r4.model.OperationOutcome.IssueType;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.StringType;
import org.opencds.cqf.fhir.cr.measure.core.SdeDef;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredMeasure.Population;

/**
 * Package-private context class for building R4 MeasureReports.
 * Extracted from R4MeasureReportBuilder inner class.
 */
class R4MeasureReportBuilderContext {
    private final Measure measure;
    private final ScoredMeasure scored;
    private final MeasureReport measureReport;

    private final HashMap<String, Reference> evaluatedResourceReferences = new HashMap<>();
    private final HashMap<String, Reference> supplementalDataReferences = new HashMap<>();
    private final Map<String, Resource> contained = new HashMap<>();

    public R4MeasureReportBuilderContext(Measure measure, ScoredMeasure scored, MeasureReport measureReport) {
        this.measure = measure;
        this.scored = scored;
        this.measureReport = measureReport;
    }

    // For error messages:
    public String getMeasureUrl() {
        return this.measure.getUrl();
    }

    public Map<String, Resource> contained() {
        return this.contained;
    }

    public void addContained(Resource r) {
        this.contained.putIfAbsent(this.getId(r), r);
    }

    public Measure measure() {
        return this.measure;
    }

    public MeasureReport report() {
        return this.measureReport;
    }

    public ScoredMeasure scored() {
        return this.scored;
    }

    boolean isIndividual() {
        return this.measureReport.getType() == MeasureReport.MeasureReportType.INDIVIDUAL;
    }

    boolean isSubjectList() {
        return this.measureReport.getType() == MeasureReport.MeasureReportType.SUBJECTLIST;
    }

    /** What the scored measure says about a population of the measure. */
    Population find(List<Population> populations, MeasureGroupPopulationComponent measurePopulation) {
        return populations.stream()
                .filter(population -> Objects.equals(population.def().id(), measurePopulation.getId()))
                .findFirst()
                .orElseThrow(() -> new InvalidRequestException(
                        "Invalid population definition for measure: %s since it's missing %s"
                                .formatted(
                                        getMeasureUrl(),
                                        measurePopulation
                                                .getCode()
                                                .getCodingFirstRep()
                                                .getCode())));
    }

    /** Contains a list of the references in the report, and returns the reference to it. */
    Reference addContainedList(Collection<String> references) {
        var list = new ListResource();
        list.setId(UUID.randomUUID().toString());
        references.forEach(reference -> list.addEntry().setItem(new Reference(reference)));
        addContained(list);
        return new Reference("#" + list.getId());
    }

    public Map<String, Reference> evaluatedResourceReferences() {
        return this.evaluatedResourceReferences;
    }

    public Map<String, Reference> supplementalDataReferences() {
        return this.supplementalDataReferences;
    }

    public Reference addSupplementalDataReference(String id) {
        validateReference(id);
        return this.supplementalDataReferences().computeIfAbsent(id, x -> new Reference(id));
    }

    public Reference addEvaluatedResourceReference(String id) {
        validateReference(id);
        return this.evaluatedResourceReferences().computeIfAbsent(id, x -> new Reference(id));
    }

    public void addCriteriaExtensionToReference(Reference reference, String criteriaId) {
        if (criteriaId == null) throw new AssertionError("CriteriaId is required for extension references");
        var ext = new Extension(EXT_CRITERIA_REFERENCE_URL, new StringType(criteriaId));
        addExtensionIfNotExists(reference, ext);
    }

    /** For a value that only the report has, or that no criteria used, so that the report contains it. */
    public void addContainedSupplementalData(Resource resource, SdeDef sde) {
        addContained(resource);
        addSupplementalData("#" + resource.getIdElement().getIdPart(), sde);
    }

    /** @param id a reference to a resource, contained or not */
    public void addSupplementalData(String id, SdeDef sde) {
        var ref = addSupplementalDataReference(id);
        addCriteriaExtensionToReference(ref, sde.id());
        if (StringUtils.isNotEmpty(sde.description())) {
            addExtensionIfNotExists(
                    ref, new Extension(EXT_POPULATION_DESCRIPTION_URL, new StringType(sde.description())));
        }
    }

    public void addCriteriaExtensionToEvaluatedResource(String resourceId, String criteriaId) {
        var ref = addEvaluatedResourceReference(resourceId);
        addCriteriaExtensionToReference(ref, criteriaId);
    }

    private String getId(Resource resource) {
        return resource.fhirType() + "/" + resource.getIdElement().getIdPart();
    }

    private void addExtensionIfNotExists(Element element, Extension ext) {
        for (var e : element.getExtension()) {
            if (e.getUrl().equals(ext.getUrl()) && e.getValue().equalsShallow(ext.getValue())) {
                return;
            }
        }

        element.addExtension(ext);
    }

    private void validateReference(String reference) {
        // Can't be null
        if (reference == null) {
            throw new NullPointerException("validated reference is null");
        }

        // If it's a contained reference, must be just the Guid and nothing else
        if (reference.startsWith("#") && reference.contains("/")) {
            throw new InvalidRequestException("Invalid contained reference: " + reference);
        }

        // If it's a full reference, it must be type/id and that's it
        if (!reference.startsWith("#") && reference.split("/").length != 2) {
            throw new InvalidRequestException("Invalid full reference: " + reference);
        }
    }

    public void addOperationOutcomes() {
        var errorMsgs = this.scored.errors();
        // Each error needs a unique id: addContained keys the contained map by resource type + id, so
        // id-less OperationOutcomes would all collapse onto the same key and only the first error (which
        // one is arbitrary, since it depends on subject evaluation order) would survive. Index-based ids
        // keep the result deterministic while preserving every per-subject error.
        for (int i = 0; i < errorMsgs.size(); i++) {
            addContained(createOperationOutcome("error-" + i, errorMsgs.get(i).text()));
        }
    }

    private OperationOutcome createOperationOutcome(String id, String errorMsg) {
        OperationOutcome op = new OperationOutcome();
        op.setId(id);
        op.addIssue()
                .setSeverity(OperationOutcome.IssueSeverity.ERROR)
                .setCode(IssueType.EXCEPTION)
                .setDiagnostics(errorMsg);
        return op;
    }
}
