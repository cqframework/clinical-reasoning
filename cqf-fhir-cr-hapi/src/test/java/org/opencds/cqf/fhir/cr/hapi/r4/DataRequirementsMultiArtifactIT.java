package org.opencds.cqf.fhir.cr.hapi.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import ca.uhn.fhir.rest.server.provider.ProviderConstants;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.UriType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.opencds.cqf.fhir.cr.hapi.r4.library.LibraryDataRequirementsProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringExtension;

/** {@code $data-requirements} for several artifacts and at the system level (CRMI 3.0.0, #1210). */
@ExtendWith(SpringExtension.class)
class DataRequirementsMultiArtifactIT extends BaseCrR4TestServer {
    private static final String ASLP_DATA_ELEMENTS = "http://example.org/sdh/dtr/aslp/Library/ASLPDataElements";
    private static final String ASLP_CONCEPTS = "http://example.org/sdh/dtr/aslp/Library/ASLPConcepts|1.0.000";
    private static final String ASLP_PLAN = "http://example.org/sdh/dtr/aslp/PlanDefinition/ASLPA1";
    private static final String ASLP_VALUESET = "http://example.org/sdh/dtr/aslp/ValueSet/aslp-a1-de2";

    @Autowired
    private LibraryDataRequirementsProvider libraryDataRequirementsProvider;

    @BeforeEach
    void loadContent() {
        loadBundle("org/opencds/cqf/fhir/cr/hapi/r4/Bundle-GenerateQuestionnaireContent.json");
    }

    // Type level, several urls

    @Test
    void severalUrlsGiveTheAggregateOfEach() {
        var dataElements = onType("Library", urls(ASLP_DATA_ELEMENTS), false);
        var concepts = onType("Library", urls(ASLP_CONCEPTS), false);

        var result = onType("Library", urls(ASLP_DATA_ELEMENTS, ASLP_CONCEPTS), false);

        assertEquals("module-definition", result.getType().getCodingFirstRep().getCode());
        assertContainsAllOf(result, dataElements);
        assertContainsAllOf(result, concepts);
    }

    @Test
    void severalUrlsWorkWithGet() {
        var post = onType("Library", urls(ASLP_DATA_ELEMENTS, ASLP_CONCEPTS), false);
        var get = onType("Library", urls(ASLP_DATA_ELEMENTS, ASLP_CONCEPTS), true);
        assertEquals(encode(post), encode(get));
    }

    @Test
    void theDeprecatedJavaMethodStillWorks() {
        var viaJava = (Library) libraryDataRequirementsProvider.getDataRequirements(
                null, null, new UriType(ASLP_DATA_ELEMENTS), null, setupRequestDetails());
        assertEquals(encode(onType("Library", urls(ASLP_DATA_ELEMENTS), false)), encode(viaJava));
    }

    // System level

    @Test
    void systemLevelWithOneUrlIsTheTypeLevelResult() {
        assertEquals(
                encode(onType("Library", urls(ASLP_DATA_ELEMENTS), false)),
                encode(onServer(urls(ASLP_DATA_ELEMENTS), false)));
    }

    @Test
    void systemLevelTakesAVersionedUrl() {
        assertEquals(
                encode(onType("Library", urls(ASLP_CONCEPTS), false)), encode(onServer(urls(ASLP_CONCEPTS), false)));
    }

    @Test
    void systemLevelTakesAReference() {
        assertEquals(
                encode(onInstance("Library", "ASLPDataElements")),
                encode(onServer(urls("Library/ASLPDataElements"), false)));
    }

    @Test
    void systemLevelAggregatesArtifactsOfDifferentTypes() {
        var library = onType("Library", urls(ASLP_DATA_ELEMENTS), false);
        var plan = onType("PlanDefinition", urls(ASLP_PLAN), false);
        var valueSet = onType("ValueSet", urls(ASLP_VALUESET), false);

        var result = onServer(urls(ASLP_DATA_ELEMENTS, ASLP_PLAN, ASLP_VALUESET), false);

        assertContainsAllOf(result, library);
        assertContainsAllOf(result, plan);
        assertContainsAllOf(result, valueSet);
        assertEquals(encode(result), encode(onServer(urls(ASLP_DATA_ELEMENTS, ASLP_PLAN, ASLP_VALUESET), true)));
    }

    @Test
    void systemLevelNeedsAUrl() {
        assertThrows(InvalidRequestException.class, () -> onServer(new Parameters(), false));
    }

    @Test
    void systemLevelUnknownUrlIsNotFound() {
        assertThrows(
                ResourceNotFoundException.class,
                () -> onServer(urls(ASLP_DATA_ELEMENTS, "http://example.org/Library/does-not-exist"), false));
    }

    @Test
    void systemLevelUnsupportedTypeIsABadRequest() {
        var error = assertThrows(
                InvalidRequestException.class,
                () -> onServer(urls("http://example.org/fhir/Measure/does-not-exist"), false));
        assertTrue(error.getMessage().contains("Measure is not supported"), error.getMessage());
    }

    private static Parameters urls(String... urls) {
        var parameters = new Parameters();
        for (var url : urls) {
            parameters.addParameter("url", new UriType(url));
        }
        return parameters;
    }

    private static void assertContainsAllOf(Library aggregate, Library part) {
        for (var dataRequirement : part.getDataRequirement()) {
            assertTrue(
                    aggregate.getDataRequirement().stream().anyMatch(d -> d.equalsDeep(dataRequirement)),
                    "Missing data requirement " + dataRequirement.getType());
        }
        for (var relatedArtifact : part.getRelatedArtifact()) {
            assertTrue(
                    aggregate.getRelatedArtifact().stream()
                            .anyMatch(r -> r.getType() == relatedArtifact.getType()
                                    && r.getResource().equals(relatedArtifact.getResource())),
                    "Missing related artifact " + relatedArtifact.getResource());
        }
        var distinctRelated = aggregate.getRelatedArtifact().stream()
                .map(r -> r.getType() + " " + r.getResource())
                .distinct()
                .count();
        assertEquals(aggregate.getRelatedArtifact().size(), distinctRelated, "Duplicate related artifacts");
    }

    private String encode(Library library) {
        return getFhirContext().newJsonParser().encodeResourceToString(library);
    }

    private Library onInstance(String type, String id) {
        return ourClient
                .operation()
                .onInstance(new IdType(type, id))
                .named(ProviderConstants.CR_OPERATION_DATAREQUIREMENTS)
                .withNoParameters(Parameters.class)
                .returnResourceType(Library.class)
                .execute();
    }

    private Library onType(String type, Parameters parameters, boolean useGet) {
        var operation = ourClient
                .operation()
                .onType(type)
                .named(ProviderConstants.CR_OPERATION_DATAREQUIREMENTS)
                .withParameters(parameters)
                .returnResourceType(Library.class);
        return useGet ? operation.useHttpGet().execute() : operation.execute();
    }

    private Library onServer(Parameters parameters, boolean useGet) {
        var operation = ourClient
                .operation()
                .onServer()
                .named(ProviderConstants.CR_OPERATION_DATAREQUIREMENTS)
                .withParameters(parameters)
                .returnResourceType(Library.class);
        return useGet ? operation.useHttpGet().execute() : operation.execute();
    }
}
