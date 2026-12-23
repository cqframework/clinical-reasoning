package org.opencds.cqf.fhir.utility.repository.ig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.context.FhirContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import org.hl7.fhir.r4.model.Attachment;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Patient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Telling the repository's own changes from others, and dropping what a changed file affects from the cache. */
class IgRepositoryCacheTest {

    private static final FhirContext FHIR = FhirContext.forR4Cached();

    @TempDir
    Path root;

    private IgRepository repository;

    @BeforeEach
    void setUp() {
        repository = new IgRepository(FHIR, root);
    }

    @Test
    void wroteLast_is_true_until_something_else_changes_the_file() throws Exception {
        var patient = new Patient();
        patient.setId("p1");
        repository.update(patient);
        var file = onlyFile();
        assertTrue(repository.wroteLast(file));

        Files.writeString(file, Files.readString(file) + " ");
        Files.setLastModifiedTime(
                file, FileTime.fromMillis(Files.getLastModifiedTime(file).toMillis() + 1000));
        assertFalse(repository.wroteLast(file));

        repository.delete(Patient.class, new IdType("Patient", "p1"));
        assertFalse(Files.exists(file));
        assertTrue(repository.wroteLast(file));

        Files.writeString(file, "{\"resourceType\": \"Patient\", \"id\": \"p1\"}");
        assertFalse(repository.wroteLast(file));

        // Written by the repository, then deleted by hand.
        repository.update(patient);
        assertTrue(repository.wroteLast(file));
        Files.delete(file);
        assertFalse(repository.wroteLast(file));
        assertFalse(repository.wroteLast(root.resolve("never-written.json")));
    }

    @Test
    void clearing_a_cql_file_drops_the_library_that_holds_its_text() throws Exception {
        var library = new Library();
        library.setId("Dates");
        library.setName("Dates");
        library.addContent(new Attachment().setContentType("text/cql").setUrl("Dates.cql"));
        repository.update(library);
        var cql = onlyFile().resolveSibling("Dates.cql");
        Files.writeString(cql, "library Dates version '1'\ndefine \"V\": 1\n");
        repository.clearCache();
        assertEquals("1", definedValue());

        Files.writeString(cql, "library Dates version '1'\ndefine \"V\": 2\n");
        assertEquals("1", definedValue()); // still cached
        repository.clearCache(List.of(cql.resolveSibling("unrelated.json")));
        assertEquals("1", definedValue()); // no .cql file among them: the Library stays
        repository.clearCache(List.of(cql));
        assertEquals("2", definedValue());
    }

    private String definedValue() {
        var library = repository.read(Library.class, new IdType("Library", "Dates"));
        var text = new String(library.getContentFirstRep().getData(), StandardCharsets.UTF_8);
        return text.substring(text.indexOf("\"V\": ") + 5).trim();
    }

    private Path onlyFile() throws Exception {
        try (var files = Files.walk(root)) {
            var all = files.filter(Files::isRegularFile).toList();
            assertEquals(1, all.size(), all::toString);
            return all.get(0);
        }
    }
}
