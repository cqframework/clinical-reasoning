package org.opencds.cqf.fhir.cr.measure.core.r4;

import static org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants.EXT_CRITERIA_REFERENCE_URL;
import static org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants.EXT_POPULATION_DESCRIPTION_URL;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import java.util.HashMap;
import java.util.Map;
import org.hl7.fhir.r4.model.Element;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.r4.model.OperationOutcome.IssueType;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.hl7.fhir.r4.model.StringType;
import org.opencds.cqf.fhir.cr.measure.core.MeasureDef;

/**
 * Package-private context class for building R4 MeasureReports.
 * Extracted from R4MeasureReportBuilder inner class.
 */
class R4MeasureReportBuilderContext {
    private final Measure measure;
    private final MeasureDef measureDef;
    private final MeasureReport measureReport;

    private final HashMap<String, Reference> evaluatedResourceReferences = new HashMap<>();
    private final HashMap<String, Reference> supplementalDataReferences = new HashMap<>();
    private final Map<String, Resource> contained = new HashMap<>();

    public R4MeasureReportBuilderContext(Measure measure, MeasureDef measureDef, MeasureReport measureReport) {
        this.measure = measure;
        this.measureDef = measureDef;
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

    public MeasureDef measureDef() {
        return this.measureDef;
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

    public boolean hasEvaluatedResource(String id) {
        validateReference(id);
        return this.evaluatedResourceReferences().containsKey(id);
    }

    public void addCriteriaExtensionToReference(Reference reference, String criteriaId) {
        if (criteriaId == null) throw new AssertionError("CriteriaId is required for extension references");
        var ext = new Extension(EXT_CRITERIA_REFERENCE_URL, new StringType(criteriaId));
        addExtensionIfNotExists(reference, ext);
    }

    public void addCriteriaExtensionToSupplementalData(Resource resource, String criteriaId, String description) {
        var id = getId(resource);

        // This is not an evaluated resource, so add it to the contained resources
        if (!hasEvaluatedResource(id)) {
            this.addContained(resource);
            id = "#" + resource.getIdElement().getIdPart();
        }
        var ref = addSupplementalDataReference(id);
        addCriteriaExtensionToReference(ref, criteriaId);
        if (description != null && !description.isEmpty()) {
            addExtensionIfNotExists(ref, new Extension(EXT_POPULATION_DESCRIPTION_URL, new StringType(description)));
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
        var errorMsgs = this.measureDef.errors();
        // Each error needs a unique id: addContained keys the contained map by resource type + id, so
        // id-less OperationOutcomes would all collapse onto the same key and only the first error (which
        // one is arbitrary, since it depends on subject evaluation order) would survive. Index-based ids
        // keep the result deterministic while preserving every per-subject error.
        for (int i = 0; i < errorMsgs.size(); i++) {
            addContained(createOperationOutcome("error-" + i, errorMsgs.get(i)));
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
