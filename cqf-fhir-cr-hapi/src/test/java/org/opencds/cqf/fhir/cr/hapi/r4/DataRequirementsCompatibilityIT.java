package org.opencds.cqf.fhir.cr.hapi.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.rest.server.exceptions.BaseServerResponseException;
import ca.uhn.fhir.rest.server.provider.ProviderConstants;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Supplier;
import org.hl7.fhir.r4.model.CanonicalType;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.UriType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.context.junit.jupiter.SpringExtension;

/**
 * Every form of {@code $data-requirements} that worked before the CRMI 3.0.0 multi-artifact change
 * (#1210) must return exactly the same Library after it. Each test compares the whole response with
 * a baseline recorded from the code before that change. ImplementationGuide is covered by
 * {@link ImplementationGuideOperationsProviderIT}: its enriched analysis is too heavy for this test.
 *
 * <p>The one intended change is a type-level request repeating {@code url} with no {@code id},
 * {@code canonical} or {@code version}: it returned the data requirements of the first url, and now
 * returns the aggregate of all of them, as CRMI 3.0.0 specifies. {@link DataRequirementsMultiArtifactIT}
 * covers it.
 *
 * <p>To record the baselines again, run with the environment variable
 * {@code CQF_WRITE_DATA_REQUIREMENTS_BASELINE=true}. Only
 * do that for a change that is meant to alter these responses.
 */
@ExtendWith(SpringExtension.class)
class DataRequirementsCompatibilityIT extends BaseCrR4TestServer {
    private static final Path BASELINE_DIR =
            Path.of("src/test/resources/org/opencds/cqf/fhir/cr/hapi/r4/data-requirements-baseline");
    private static final boolean WRITE_BASELINE = "true".equals(System.getenv("CQF_WRITE_DATA_REQUIREMENTS_BASELINE"));

    private static final String ASLP_DATA_ELEMENTS = "http://example.org/sdh/dtr/aslp/Library/ASLPDataElements";
    private static final String ASLP_CONCEPTS = "http://example.org/sdh/dtr/aslp/Library/ASLPConcepts";
    private static final String ASLP_PLAN = "http://example.org/sdh/dtr/aslp/PlanDefinition/ASLPA1";
    private static final String ASLP_VALUESET = "http://example.org/sdh/dtr/aslp/ValueSet/aslp-a1-de2";

    @BeforeEach
    void loadContent() {
        loadBundle("org/opencds/cqf/fhir/cr/hapi/r4/Bundle-GenerateQuestionnaireContent.json");
    }

    // Instance level

    @Test
    void libraryInstance() {
        assertMatchesBaseline("library-instance", () -> onInstance("Library", "ASLPDataElements", new Parameters()));
    }

    @Test
    void planDefinitionInstance() {
        assertMatchesBaseline(
                "plandefinition-instance", () -> onInstance("PlanDefinition", "ASLPA1", new Parameters()));
    }

    // Type level, with each of the parameters accepted before the change

    @Test
    void libraryTypeById() {
        var parameters = new Parameters();
        parameters.addParameter("id", new StringType("ASLPDataElements"));
        assertMatchesBaseline("library-type-id", () -> onType("Library", parameters, false));
    }

    @Test
    void libraryTypeByUrl() {
        assertMatchesBaseline("library-type-url", () -> onType("Library", url(ASLP_DATA_ELEMENTS), false));
    }

    @Test
    void libraryTypeByUrlWithGet() {
        assertMatchesBaseline("library-type-url", () -> onType("Library", url(ASLP_DATA_ELEMENTS), true));
    }

    @Test
    void libraryTypeByUrlAndVersion() {
        var parameters = url(ASLP_CONCEPTS);
        parameters.addParameter("version", new StringType("1.0.000"));
        assertMatchesBaseline("library-type-url-version", () -> onType("Library", parameters, false));
    }

    @Test
    void libraryTypeByCanonical() {
        var parameters = new Parameters();
        parameters.addParameter("canonical", new CanonicalType(ASLP_CONCEPTS + "|1.0.000"));
        assertMatchesBaseline("library-type-url-version", () -> onType("Library", parameters, false));
    }

    @Test
    void planDefinitionTypeByUrl() {
        assertMatchesBaseline("plandefinition-type-url", () -> onType("PlanDefinition", url(ASLP_PLAN), false));
    }

    @Test
    void valueSetTypeByUrl() {
        assertMatchesBaseline("valueset-type-url", () -> onType("ValueSet", url(ASLP_VALUESET), false));
    }

    // Several urls with a parameter that selects one artifact: HAPI used to bind only the first url,
    // so these requests returned the data requirements of the first artifact, and still do.

    @Test
    void severalUrlsWithAVersionUseTheFirstUrl() {
        var parameters = url(ASLP_CONCEPTS);
        parameters.addParameter("url", new UriType(ASLP_DATA_ELEMENTS));
        parameters.addParameter("version", new StringType("1.0.000"));
        assertMatchesBaseline("library-type-url-version", () -> onType("Library", parameters, false));
    }

    @Test
    void severalUrlsWithAnIdUseTheFirstUrl() {
        var parameters = url(ASLP_DATA_ELEMENTS);
        parameters.addParameter("url", new UriType(ASLP_CONCEPTS + "|1.0.000"));
        parameters.addParameter("id", new StringType("ASLPConcepts"));
        assertMatchesBaseline("library-type-url", () -> onType("Library", parameters, false));
    }

    // Errors keep their status code

    @Test
    void libraryTypeByUnknownUrlKeepsItsError() {
        var error = assertThrows(
                BaseServerResponseException.class,
                () -> onType("Library", url("http://example.org/Library/does-not-exist"), false));
        assertMatchesBaseline("library-type-unknown-url-status", String.valueOf(error.getStatusCode()));
    }

    @Test
    void libraryInstanceUnknownIdKeepsItsError() {
        var error = assertThrows(
                BaseServerResponseException.class, () -> onInstance("Library", "does-not-exist", new Parameters()));
        assertMatchesBaseline("library-instance-unknown-id-status", String.valueOf(error.getStatusCode()));
    }

    private static Parameters url(String url) {
        var parameters = new Parameters();
        parameters.addParameter("url", new UriType(url));
        return parameters;
    }

    private Library onInstance(String type, String id, Parameters parameters) {
        return ourClient
                .operation()
                .onInstance(new IdType(type, id))
                .named(ProviderConstants.CR_OPERATION_DATAREQUIREMENTS)
                .withParameters(parameters)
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

    private void assertMatchesBaseline(String name, Supplier<Library> call) {
        var json = getFhirContext().newJsonParser().setPrettyPrint(true).encodeResourceToString(call.get());
        assertMatchesBaseline(name, json);
    }

    private static void assertMatchesBaseline(String name, String actual) {
        var file = BASELINE_DIR.resolve(name + ".txt");
        try {
            if (WRITE_BASELINE) {
                Files.createDirectories(BASELINE_DIR);
                Files.writeString(file, actual, StandardCharsets.UTF_8);
                return;
            }
            assertTrue(Files.exists(file), "No baseline recorded for " + name);
            // A Windows checkout may have converted the baseline to CRLF line endings
            assertEquals(
                    normalizeLineEndings(Files.readString(file, StandardCharsets.UTF_8)),
                    normalizeLineEndings(actual),
                    "Response changed for " + name);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String normalizeLineEndings(String text) {
        // Raw carriage returns never occur in the encoded JSON itself (they would be escaped)
        return text.replace("\r", "").stripTrailing();
    }
}
