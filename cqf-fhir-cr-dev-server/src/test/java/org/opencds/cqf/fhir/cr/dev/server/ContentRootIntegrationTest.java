package org.opencds.cqf.fhir.cr.dev.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.context.FhirContext;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Composition;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The server pointed at a folder ({@code cqf.server.content-root}): a KALM project with a
 * GraphDefinition under {@code src/fhir} and one patient's data under {@code tests/data/fhir}. Reads,
 * searches, writes and GraphDefinition {@code $apply} all go to the files. The folder is copied to a
 * temporary directory first, so writes never touch the test resources.
 */
@SpringBootTest(classes = Application.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ContentRootIntegrationTest {

    static final Path ROOT = copyOf(Path.of("src/test/resources/content-root-kalm"));

    @DynamicPropertySource
    static void contentRoot(DynamicPropertyRegistry registry) {
        registry.add("cqf.server.content-root", ROOT::toString);
    }

    @Value("${local.server.port}")
    int port;

    private final FhirContext fhirContext = FhirContext.forR4Cached();
    private HttpClient http;
    private String baseUrl;

    @BeforeAll
    void setupClient() {
        http = HttpClient.newHttpClient();
        baseUrl = "http://localhost:" + port + "/fhir";
    }

    @Test
    void reads_a_patient_from_its_compartment_folder() throws Exception {
        var resp = get("/Patient/p1");
        assertEquals(200, resp.statusCode(), resp::body);
        assertTrue(resp.body().contains("Mensah"));
    }

    @Test
    void searches_a_patients_data() throws Exception {
        var resp = get("/Observation?patient=Patient/p1");
        assertEquals(200, resp.statusCode(), resp::body);
        var bundle = fhirContext.newJsonParser().parseResource(Bundle.class, resp.body());
        // `patient` is `subject.where(resolve() is Patient)` in R4: it must match without a server.
        var ids = bundle.getEntry().stream()
                .map(e -> e.getResource().getIdElement().getIdPart())
                .collect(Collectors.toList());
        assertTrue(ids.contains("o1"), resp::body);
        // Another patient's data is not in this patient's results.
        assertEquals(get("/Observation?patient=Patient/nobody").body().contains("\"entry\""), false);
    }

    @Test
    void writes_go_to_the_folder() throws Exception {
        var body = """
                {"resourceType":"Observation","id":"o2","status":"final",
                 "subject":{"reference":"Patient/p1"},"code":{"text":"Diastolic blood pressure"},
                 "valueQuantity":{"value":92,"unit":"mmHg"}}""";
        var resp = http.send(
                HttpRequest.newBuilder(URI.create(baseUrl + "/Observation/o2"))
                        .header("Content-Type", "application/fhir+json")
                        .PUT(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertTrue(resp.statusCode() == 200 || resp.statusCode() == 201, resp::body);
        try (var files = Files.walk(ROOT)) {
            var written = files.filter(p -> p.getFileName().toString().equals("o2.json"))
                    .map(Path::toString)
                    .collect(Collectors.toList());
            assertEquals(1, written.size(), () -> "o2.json under " + ROOT + ": " + written);
        }
    }

    @Test
    void hand_edits_show_on_the_next_request() throws Exception {
        var file = ROOT.resolve("tests/data/fhir/shared/practitioner/dr1.json");
        assertTrue(get("/Practitioner/dr1").body().contains("Lee"));
        Files.writeString(
                file,
                "{ \"resourceType\": \"Practitioner\", \"id\": \"dr1\", \"name\": [{ \"family\": \"Okafor\" }] }");
        // The watcher clears the cache when the file changes; give the file system a moment to tell it.
        var deadline = System.currentTimeMillis() + 20_000;
        String body;
        do {
            Thread.sleep(200);
            body = get("/Practitioner/dr1").body();
        } while (!body.contains("Okafor") && System.currentTimeMillis() < deadline);
        assertTrue(body.contains("Okafor"), body);
    }

    @Test
    void plan_definition_apply_passes_parameters_to_its_library_and_recompiles_edited_cql() throws Exception {
        assertEquals(List.of("Only before 2026"), proposed("2025-06-01"));
        assertEquals(List.of(), proposed("2027-06-01"));
        // Edit the .cql file by hand: the next apply compiles the new logic.
        var cql = ROOT.resolve("src/cql/Dates.cql");
        Files.writeString(cql, Files.readString(cql).replace("AsOf < @2026-01-01T", "AsOf >= @2026-01-01T"));
        var deadline = System.currentTimeMillis() + 20_000;
        List<String> after;
        do {
            Thread.sleep(200);
            after = proposed("2027-06-01");
        } while (after.isEmpty() && System.currentTimeMillis() < deadline);
        assertEquals(List.of("Only before 2026"), after);
    }

    /** The titles of the actions PlanDefinition/dated proposes for p1 as of a date. */
    private List<String> proposed(String asOf) throws Exception {
        var resp = post("/PlanDefinition/dated/$r5.apply", """
                {"resourceType": "Parameters", "parameter": [
                  {"name": "subject", "valueString": "Patient/p1"},
                  {"name": "parameters", "resource": {"resourceType": "Parameters", "parameter": [
                    {"name": "AsOf", "valueDateTime": "%s"}]}}]}""".formatted(asOf));
        assertEquals(200, resp.statusCode(), resp::body);
        var body = new com.fasterxml.jackson.databind.ObjectMapper().readTree(resp.body());
        var group = body.at("/parameter/0/resource/entry/0/resource");
        assertTrue(!resp.body().contains("\"OperationOutcome\""), resp.body());
        var titles = new java.util.ArrayList<String>();
        group.path("action").forEach(a -> titles.add(a.path("title").asText()));
        return titles;
    }

    @Test
    void graph_definition_apply_returns_a_composition_led_bundle() throws Exception {
        var resp = get("/GraphDefinition/case-summary/$apply?subject=Patient/p1&practitioner=Practitioner/dr1");
        assertEquals(200, resp.statusCode(), resp::body);
        var bundle = fhirContext.newJsonParser().parseResource(Bundle.class, resp.body());
        var composition = (Composition) bundle.getEntryFirstRep().getResource();
        var titles = composition.getSection().stream()
                .map(Composition.SectionComponent::getTitle)
                .collect(Collectors.toList());
        assertEquals(java.util.List.of("problems", "readings"), titles, resp::body);
        var problems = composition.getSection().get(0).getSection().get(0).getEntry();
        var readings = composition.getSection().get(1).getSection().get(0).getEntry();
        assertEquals(
                "Condition/c1",
                problems.get(0).getReferenceElement().toUnqualifiedVersionless().getValue());
        assertEquals(
                "Observation/o1",
                readings.get(0).getReferenceElement().toUnqualifiedVersionless().getValue());
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        return http.send(
                HttpRequest.newBuilder(URI.create(baseUrl + path))
                        .header("Accept", "application/fhir+json")
                        .header("Content-Type", "application/fhir+json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(
                HttpRequest.newBuilder(URI.create(baseUrl + path))
                        .header("Accept", "application/fhir+json")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static Path copyOf(Path source) {
        try {
            var target = Files.createTempDirectory("content-root-");
            try (var paths = Files.walk(source)) {
                for (var p : (Iterable<Path>) paths::iterator) {
                    var to = target.resolve(source.relativize(p).toString());
                    if (Files.isDirectory(p)) Files.createDirectories(to);
                    else Files.copy(p, to);
                }
            }
            return target;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
