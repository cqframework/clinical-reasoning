package org.opencds.cqf.fhir.cr.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import ca.uhn.fhir.context.FhirContext;
import java.util.List;
import org.hl7.fhir.r4.model.CanonicalType;
import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.DataRequirement;
import org.hl7.fhir.r4.model.Enumerations.PublicationStatus;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.ParameterDefinition;
import org.hl7.fhir.r4.model.RelatedArtifact;
import org.hl7.fhir.r4.model.RelatedArtifact.RelatedArtifactType;
import org.junit.jupiter.api.Test;

class DataRequirementsAggregatorTest {
    private static final FhirContext R4 = FhirContext.forR4Cached();
    private static final FhirContext DSTU3 = FhirContext.forDstu3Cached();
    private static final String ROLE = "http://hl7.org/fhir/uv/crmi/StructureDefinition/crmi-dependencyRole";

    @Test
    void oneLibraryIsReturnedAsItIs() {
        var library = library(PublicationStatus.ACTIVE);
        assertSame(library, DataRequirementsAggregator.aggregate(R4, List.of(library)));
    }

    @Test
    void noLibraryIsAnError() {
        assertThrows(IllegalArgumentException.class, () -> DataRequirementsAggregator.aggregate(R4, List.of()));
    }

    @Test
    void severalLibrariesGiveOneModuleDefinition() {
        var result = aggregate(library(PublicationStatus.ACTIVE), library(PublicationStatus.ACTIVE));
        assertEquals("EffectiveDataRequirements", result.getName());
        assertEquals("module-definition", result.getType().getCodingFirstRep().getCode());
        assertEquals(PublicationStatus.ACTIVE, result.getStatus());
    }

    @Test
    void differentStatusesGiveUnknown() {
        var result = aggregate(library(PublicationStatus.ACTIVE), library(PublicationStatus.DRAFT));
        assertEquals(PublicationStatus.UNKNOWN, result.getStatus());
    }

    @Test
    void dataRequirementsAndParametersAreCombinedWithoutDuplicates() {
        var a = library(PublicationStatus.ACTIVE);
        a.addDataRequirement(dataRequirement("Condition"));
        a.addDataRequirement(dataRequirement("Observation"));
        a.addParameter(parameter("Measurement Period"));
        var b = library(PublicationStatus.ACTIVE);
        b.addDataRequirement(dataRequirement("Observation"));
        b.addDataRequirement(dataRequirement("Encounter"));
        b.addParameter(parameter("Measurement Period"));
        b.addParameter(parameter("Patient"));

        var result = aggregate(a, b);

        assertEquals(
                List.of("Condition", "Observation", "Encounter"),
                result.getDataRequirement().stream()
                        .map(DataRequirement::getType)
                        .toList());
        assertEquals(
                List.of("Measurement Period", "Patient"),
                result.getParameter().stream().map(ParameterDefinition::getName).toList());
    }

    @Test
    void aSharedDependencyIsListedOnceWithTheExtensionsOfEach() {
        var a = library(PublicationStatus.ACTIVE);
        a.addRelatedArtifact(dependency("http://example.org/ValueSet/vs|1.0", "key"));
        a.addRelatedArtifact(dependency("http://example.org/Library/common|2.0", null));
        var b = library(PublicationStatus.ACTIVE);
        b.addRelatedArtifact(dependency("http://example.org/ValueSet/vs|1.0", "key"));
        b.addRelatedArtifact(dependency("http://example.org/ValueSet/vs|1.0", "test"));
        b.addRelatedArtifact(new RelatedArtifact()
                .setType(RelatedArtifactType.COMPOSEDOF)
                .setResource("http://example.org/ValueSet/vs|1.0"));

        var result = aggregate(a, b);

        var related = result.getRelatedArtifact();
        assertEquals(3, related.size());
        assertEquals("http://example.org/ValueSet/vs|1.0", related.get(0).getResource());
        assertEquals(RelatedArtifactType.DEPENDSON, related.get(0).getType());
        assertEquals(
                List.of("key", "test"),
                related.get(0).getExtensionsByUrl(ROLE).stream()
                        .map(e -> ((CodeType) e.getValue()).getCode())
                        .toList());
        assertEquals("http://example.org/Library/common|2.0", related.get(1).getResource());
        // Another type for the same resource is another entry
        assertEquals(RelatedArtifactType.COMPOSEDOF, related.get(2).getType());
    }

    @Test
    void relatedArtifactsWithoutAResourceAreDeduplicatedByContent() {
        var a = library(PublicationStatus.ACTIVE);
        a.addRelatedArtifact(documentation("http://example.org/docs"));
        var b = library(PublicationStatus.ACTIVE);
        b.addRelatedArtifact(documentation("http://example.org/docs"));
        b.addRelatedArtifact(documentation("http://example.org/other"));

        assertEquals(2, aggregate(a, b).getRelatedArtifact().size());
    }

    @Test
    void theInputsAreNotChanged() {
        var a = library(PublicationStatus.ACTIVE);
        a.addRelatedArtifact(dependency("http://example.org/ValueSet/vs|1.0", "key"));
        var b = library(PublicationStatus.ACTIVE);
        b.addRelatedArtifact(dependency("http://example.org/ValueSet/vs|1.0", "test"));

        aggregate(a, b);

        assertEquals(1, a.getRelatedArtifactFirstRep().getExtension().size());
        assertEquals(1, b.getRelatedArtifactFirstRep().getExtension().size());
    }

    @Test
    void dstu3DependenciesAreMergedByReference() {
        var a = new org.hl7.fhir.dstu3.model.Library();
        a.setStatus(org.hl7.fhir.dstu3.model.Enumerations.PublicationStatus.ACTIVE);
        a.addRelatedArtifact(dstu3Dependency("Library/common"));
        var b = new org.hl7.fhir.dstu3.model.Library();
        b.setStatus(org.hl7.fhir.dstu3.model.Enumerations.PublicationStatus.ACTIVE);
        b.addRelatedArtifact(dstu3Dependency("Library/common"));
        b.addRelatedArtifact(dstu3Dependency("Library/other"));

        var result = (org.hl7.fhir.dstu3.model.Library) DataRequirementsAggregator.aggregate(DSTU3, List.of(a, b));

        assertEquals(2, result.getRelatedArtifact().size());
    }

    private static Library aggregate(Library... libraries) {
        return (Library) DataRequirementsAggregator.aggregate(R4, List.of(libraries));
    }

    private static Library library(PublicationStatus status) {
        var library = new Library();
        library.setName("EffectiveDataRequirements");
        library.setStatus(status);
        library.getType().addCoding().setCode("module-definition");
        return library;
    }

    private static DataRequirement dataRequirement(String type) {
        return new DataRequirement().setType(type);
    }

    private static ParameterDefinition parameter(String name) {
        return new ParameterDefinition()
                .setName(name)
                .setUse(ParameterDefinition.ParameterUse.IN)
                .setType("Period");
    }

    private static RelatedArtifact dependency(String canonical, String role) {
        var relatedArtifact = new RelatedArtifact()
                .setType(RelatedArtifactType.DEPENDSON)
                .setResourceElement(new CanonicalType(canonical));
        if (role != null) {
            relatedArtifact.addExtension(ROLE, new CodeType(role));
        }
        return relatedArtifact;
    }

    private static RelatedArtifact documentation(String url) {
        return new RelatedArtifact().setType(RelatedArtifactType.DOCUMENTATION).setUrl(url);
    }

    private static org.hl7.fhir.dstu3.model.RelatedArtifact dstu3Dependency(String reference) {
        return new org.hl7.fhir.dstu3.model.RelatedArtifact()
                .setType(org.hl7.fhir.dstu3.model.RelatedArtifact.RelatedArtifactType.DEPENDSON)
                .setResource(new org.hl7.fhir.dstu3.model.Reference(reference));
    }
}
