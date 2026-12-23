package org.opencds.cqf.fhir.cr.dev.server;

import ca.uhn.fhir.context.FhirContext;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.cqframework.cql.cql2elm.model.CompiledLibrary;
import org.hl7.elm.r1.VersionedIdentifier;
import org.hl7.fhir.r4.model.Library;
import org.opencds.cqf.fhir.utility.repository.ig.IgRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What a change to the content root drops from the server's caches: the parsed resources of the files that changed,
 * and the compiled CQL libraries they define, with every library that includes one of those. Files the repository
 * wrote or deleted itself are left alone: it has already cached what it wrote.
 */
public final class ContentRootChanges implements ContentRootWatcher.Listener {

    private static final Logger logger = LoggerFactory.getLogger(ContentRootChanges.class);
    private static final Pattern CQL_LIBRARY =
            Pattern.compile("(?m)^\\s*library\\s+(?:\"([^\"]+)\"|([A-Za-z_][\\w.]*))");

    private final IgRepository repository;
    private final Map<VersionedIdentifier, CompiledLibrary> libraries;
    private final FhirContext fhirContext;

    public ContentRootChanges(
            IgRepository repository, Map<VersionedIdentifier, CompiledLibrary> libraries, FhirContext fhirContext) {
        this.repository = repository;
        this.libraries = libraries;
        this.fhirContext = fhirContext;
    }

    @Override
    public void changed(Set<Path> files) {
        var outside = files.stream().filter(f -> !repository.wroteLast(f)).toList();
        if (outside.isEmpty()) {
            return;
        }
        repository.clearCache(outside);
        var names = new HashSet<String>();
        outside.forEach(f -> names.addAll(libraryNames(f)));
        var evicted = evict(libraries, names);
        logger.debug("Content root changed: {}; recompiling {}", outside, evicted);
    }

    @Override
    public void lostTrack() {
        repository.clearCache();
        libraries.clear();
        logger.debug("Content root changes were missed: cleared every cached resource and library");
    }

    /**
     * The names of the CQL libraries a file defines, as the compiled-library cache keys them: a .cql file's library
     * name (and its file name), a Library resource's name (and its id). A file that is gone is known by its name
     * only: a .cql file, a "Library-" file, or a file in a "library" folder.
     */
    Set<String> libraryNames(Path file) {
        var fileName = file.getFileName().toString();
        var dot = fileName.lastIndexOf('.');
        var stem = dot < 0 ? fileName : fileName.substring(0, dot);
        var extension = dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase();
        var exists = Files.isRegularFile(file);
        if (extension.equals("cql")) {
            return cqlNames(file, stem, exists);
        }
        var names = new HashSet<String>();
        if (stem.startsWith("Library-")) {
            names.add(stem.substring("Library-".length()));
        } else if (inLibraryFolder(file)) {
            names.add(stem);
        }
        if (exists && (extension.equals("json") || extension.equals("xml"))) {
            names.addAll(libraryResourceNames(file, extension));
        }
        return names;
    }

    /** A .cql file: its file name, and the library name it declares when it can be read. */
    private static Set<String> cqlNames(Path file, String stem, boolean exists) {
        var names = new HashSet<String>();
        names.add(stem);
        if (!exists) {
            return names;
        }
        try {
            var m = CQL_LIBRARY.matcher(Files.readString(file));
            if (m.find()) {
                names.add(m.group(1) != null ? m.group(1) : m.group(2));
            }
        } catch (IOException e) {
            logger.debug("Could not read {}", file, e);
        }
        return names;
    }

    private static boolean inLibraryFolder(Path file) {
        var parent = file.getParent();
        return parent != null
                && parent.getFileName() != null
                && parent.getFileName().toString().equalsIgnoreCase("library");
    }

    /** A JSON or XML file holding a Library resource: its name and its id. */
    private Set<String> libraryResourceNames(Path file, String extension) {
        var names = new HashSet<String>();
        try {
            var text = Files.readString(file);
            if (!text.contains("Library")) {
                return names;
            }
            var parser = extension.equals("json") ? fhirContext.newJsonParser() : fhirContext.newXmlParser();
            if (parser.parseResource(text) instanceof Library library) {
                if (library.hasName()) {
                    names.add(library.getName());
                }
                if (library.getIdElement().hasIdPart()) {
                    names.add(library.getIdElement().getIdPart());
                }
            }
        } catch (IOException | RuntimeException e) {
            logger.debug("Could not read {} as a resource", file, e);
        }
        return names;
    }

    /**
     * Drops the compiled libraries with these names and, since a library is compiled against the ones it includes,
     * every library that includes a dropped one. Returns the names dropped.
     */
    static Set<String> evict(Map<VersionedIdentifier, CompiledLibrary> libraries, Set<String> names) {
        var gone = new HashSet<String>();
        if (names.isEmpty()) {
            return gone;
        }
        var more = true;
        while (more) {
            more = false;
            for (var it = libraries.entrySet().iterator(); it.hasNext(); ) {
                var entry = it.next();
                var id = entry.getKey().getId();
                if (names.contains(id) || includesAny(entry.getValue(), gone) || includesAny(entry.getValue(), names)) {
                    it.remove();
                    more |= gone.add(id);
                }
            }
        }
        return gone;
    }

    private static boolean includesAny(CompiledLibrary compiled, Set<String> names) {
        if (names.isEmpty() || compiled == null || compiled.getLibrary() == null) {
            return false;
        }
        var includes = compiled.getLibrary().getIncludes();
        return includes != null && includes.getDef().stream().anyMatch(d -> names.contains(d.getPath()));
    }
}
