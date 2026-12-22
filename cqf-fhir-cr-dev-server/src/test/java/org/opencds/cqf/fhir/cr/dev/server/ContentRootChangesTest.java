package org.opencds.cqf.fhir.cr.dev.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.context.FhirContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.cqframework.cql.cql2elm.model.CompiledLibrary;
import org.hl7.elm.r1.IncludeDef;
import org.hl7.elm.r1.Library;
import org.hl7.elm.r1.VersionedIdentifier;
import org.hl7.fhir.r4.model.IdType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opencds.cqf.fhir.utility.repository.ig.IgRepository;

class ContentRootChangesTest {

    private static final FhirContext FHIR = FhirContext.forR4Cached();

    @TempDir
    Path root;

    private IgRepository repository;
    private Map<VersionedIdentifier, CompiledLibrary> libraries;
    private ContentRootChanges changes;

    @BeforeEach
    void setUp() {
        repository = new IgRepository(FHIR, root);
        libraries = new ConcurrentHashMap<>();
        compiled("Dates");
        compiled("UsesDates", "Dates");
        compiled("UsesUsesDates", "UsesDates");
        compiled("Other");
        changes = new ContentRootChanges(repository, libraries, FHIR);
    }

    @Test
    void the_repositorys_own_write_drops_nothing_a_later_edit_of_the_same_file_does() throws Exception {
        var library = new org.hl7.fhir.r4.model.Library();
        library.setId(new IdType("Library", "Dates"));
        library.setName("Dates");
        repository.update(library);
        var file = onlyFile();
        assertTrue(repository.wroteLast(file));

        changes.changed(Set.of(file));
        assertEquals(Set.of("Dates", "UsesDates", "UsesUsesDates", "Other"), cached());

        // Edited by hand afterwards: the library and every library compiled against it go, the rest stay.
        Files.writeString(file, Files.readString(file).replace("\"Dates\"", "\"Dates\" "));
        Files.setLastModifiedTime(
                file, FileTime.fromMillis(Files.getLastModifiedTime(file).toMillis() + 1000));
        assertFalse(repository.wroteLast(file));
        changes.changed(Set.of(file));
        assertEquals(Set.of("Other"), cached());
    }

    @Test
    void a_cql_file_is_known_by_its_library_name_and_its_file_name() throws Exception {
        var cql = Files.writeString(root.resolve("dates-logic.cql"), "// header\nlibrary Dates version '1.0.0'\n");
        assertEquals(Set.of("dates-logic", "Dates"), changes.libraryNames(cql));
        Files.delete(cql);
        assertEquals(Set.of("dates-logic"), changes.libraryNames(cql));
    }

    @Test
    void a_resource_file_names_a_library_only_if_it_is_or_was_one() throws Exception {
        var plan = Files.writeString(
                root.resolve("dated.json"), "{\"resourceType\": \"PlanDefinition\", \"id\": \"dated\"}");
        assertEquals(Set.of(), changes.libraryNames(plan));

        var library = Files.writeString(
                root.resolve("logic.json"), "{\"resourceType\": \"Library\", \"id\": \"logic\", \"name\": \"Dates\"}");
        assertEquals(Set.of("logic", "Dates"), changes.libraryNames(library));

        // Gone: only the file name can tell.
        assertEquals(Set.of("Dates"), changes.libraryNames(root.resolve("Library-Dates.json")));
        assertEquals(Set.of("Dates"), changes.libraryNames(root.resolve("library/Dates.json")));
        assertEquals(Set.of(), changes.libraryNames(root.resolve("plandefinition/dated.json")));
    }

    @Test
    void a_data_file_changed_by_hand_drops_no_library_missed_changes_drop_everything() throws Exception {
        changes.changed(Set.of(root.resolve("tests/data/fhir/patient/p1/Patient-p1.json")));
        assertEquals(Set.of("Dates", "UsesDates", "UsesUsesDates", "Other"), cached());
        changes.lostTrack();
        assertEquals(Set.of(), cached());
    }

    private Path onlyFile() throws Exception {
        try (var files = Files.walk(root)) {
            var all = files.filter(Files::isRegularFile).toList();
            assertEquals(1, all.size(), all::toString);
            return all.get(0);
        }
    }

    private Set<String> cached() {
        return libraries.keySet().stream().map(VersionedIdentifier::getId).collect(Collectors.toSet());
    }

    private void compiled(String name, String... includes) {
        var library = new Library();
        if (includes.length > 0) {
            var defs = new Library.Includes();
            for (var include : includes) {
                defs.getDef().add(new IncludeDef().withPath(include));
            }
            library.setIncludes(defs);
        }
        var compiled = new CompiledLibrary();
        compiled.setLibrary(library);
        libraries.put(new VersionedIdentifier().withId(name).withVersion("1.0.0"), compiled);
    }
}
