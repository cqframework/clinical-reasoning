package org.opencds.cqf.fhir.cr.measure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Serializable;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.common.CodeDef;
import org.opencds.cqf.fhir.cr.measure.common.ConceptDef;
import org.opencds.cqf.fhir.cr.measure.common.EffectivePeriod;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring;
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.SdeDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierComponentDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef;

/**
 * Keeps measure evaluation a pipeline: definitions, CQL results, rows, totals, scores, report.
 * <p>
 * If one of these fails, the change most likely belongs in another stage. See "Measure Evaluation
 * Pipeline" in the developer guide.
 */
class ArchitectureTest {

    private static final Path SOURCES = Path.of("src/main/java/org/opencds/cqf/fhir/cr/measure");

    /** All stages between the definitions and the scores. */
    private static final Path CORE = Path.of("../cqf-fhir-cr-measure/src/commonMain/kotlin");

    /** What a definition can be made of, besides collections of these and other definitions. */
    private static final Set<Class<?>> VALUES = Set.of(String.class, boolean.class, EffectivePeriod.class);

    /**
     * Results on a definition would tie the evaluation of all members together in memory. Everything
     * that can be reached from a measure's definition is checked, so a new part is too.
     */
    @Test
    void definitionsHaveNoRoomForResults() {
        var checked = new HashSet<Class<?>>();
        checkDefinition(MeasureDef.class, checked);
        assertTrue(checked.containsAll(Set.of(GroupDef.class, PopulationDef.class, StratifierDef.class, SdeDef.class)));
    }

    private static void checkDefinition(Class<?> definition, Set<Class<?>> checked) {
        if (!checked.add(definition)) {
            return;
        }
        assertTrue(Modifier.isFinal(definition.getModifiers()), definition + " can be extended");
        assertTrue(Serializable.class.isAssignableFrom(definition), definition + " cannot be sent to another process");
        for (var field : definition.getDeclaredFields()) {
            // Synthetic are those that the coverage agent adds, and a companion only has constants
            if (!field.isSynthetic() && !field.getName().equals("Companion")) {
                assertTrue(Modifier.isFinal(field.getModifiers()), field + " can be reassigned");
                checkType(field.getGenericType(), field, checked);
            }
        }
    }

    private static void checkType(Type type, Field field, Set<Class<?>> checked) {
        if (type instanceof ParameterizedType collection) {
            assertTrue(Set.of(List.class, Map.class).contains(collection.getRawType()), field + " is not allowed");
            for (var argument : collection.getActualTypeArguments()) {
                checkType(argument, field, checked);
            }
        } else if (type instanceof Class<?> named && named.getName().endsWith("Def")) {
            checkDefinition(named, checked);
        } else {
            assertTrue(
                    VALUES.contains(type) || type instanceof Class<?> named && named.isEnum(),
                    field + " is not something that a measure defines");
        }
    }

    @Test
    void collectionsInDefinitionsCannotBeChanged() throws IllegalAccessException {
        var basis = new CodeDef(null, "boolean");
        var code = new ConceptDef(new ArrayList<>(List.of(basis)), null);
        var evidence = new SupportingEvidenceDef("Evidence", "http://example.com", null, "evidence", null, code);
        var population = new PopulationDef(
                "id",
                code,
                MeasurePopulationType.INITIALPOPULATION,
                "Criteria",
                basis,
                new ArrayList<>(List.of(evidence)));
        var stratifier = new StratifierDef(
                "id",
                code,
                null,
                MeasureStratifierType.VALUE,
                new ArrayList<>(List.of(new StratifierComponentDef("id", code, "Value"))));
        var group = new GroupDef(
                "id",
                code,
                new ArrayList<>(List.of(stratifier)),
                new ArrayList<>(List.of(population)),
                MeasureScoring.COHORT,
                false,
                null,
                basis);
        var sde = new SdeDef("id", code, "Data");
        var measure =
                new MeasureDef("Measure/1", null, null, new ArrayList<>(List.of(group)), new ArrayList<>(List.of(sde)));

        for (var definition : List.of(measure, group, population, stratifier, code)) {
            int collections = 0;
            for (var field : definition.getClass().getDeclaredFields()) {
                field.setAccessible(true);
                var value = field.get(definition);
                if (value instanceof Collection<?> items) {
                    collections++;
                    assertThrows(UnsupportedOperationException.class, items::clear, field.toString());
                } else if (value instanceof Map<?, ?> map) {
                    collections++;
                    assertThrows(UnsupportedOperationException.class, map::clear, field.toString());
                }
            }
            assertTrue(collections > 0, definition + " has none");
        }
    }

    /** A static that can change would let one evaluation affect another. */
    @Test
    void nothingIsSharedBetweenEvaluations() throws IOException {
        assertNoMatch(
                Pattern.compile("^\\s*(?=.*\\bstatic\\b)(?!.*\\b(final|class|record|enum|interface|import)\\b)[^(]*[;=]"
                        + "|static final .*\\b(Atomic\\w+|ThreadLocal|ConcurrentHashMap)\\b"),
                List.of(),
                SOURCES);
        // Those of a file, or of an object in it. Those of a class are indented the same as the latter.
        assertNoMatch(
                Pattern.compile("^(\\w+ )*(var|lateinit) |\\b(Atomic\\w+|ThreadLocal|ConcurrentHashMap)\\b"),
                List.of(),
                CORE);
        assertNoMatchInObjects(Pattern.compile("^\\s+(\\w+ )*var |= *(mutable\\w+Of|ArrayList|\\w*Hash(Map|Set))\\b"));
    }

    /** A FHIR version is mapped to the definitions at the start, and from the scores at the end. */
    @Test
    void theCoreHasNoFhirVersion() throws IOException {
        assertNoMatch(
                Pattern.compile("org\\.hl7\\.fhir\\.(dstu\\d|r\\d)|cr\\.measure\\.(dstu3|r4)|"
                        + "(for|convertToFhir)(Dstu3|R4)|FhirVersionEnum\\.(DSTU|R\\d)"),
                List.of(),
                SOURCES.resolve("common"),
                CORE);
    }

    /** What reads FHIR with a library stays outside, so that the core can run where there is none. */
    @Test
    void theCoreHasNoFhirLibrary() throws IOException {
        assertNoMatch(Pattern.compile("ca\\.uhn|org\\.hl7\\.fhir|import java"), List.of(), CORE);
    }

    /**
     * Whatever is counted, compared or scored is the same for every version, and so comes earlier. A new
     * class for a version should not have to be added here.
     */
    @Test
    void codeForAVersionOnlyMaps() throws IOException {
        assertNoMatch(
                Pattern.compile("CqlEvaluationResult|CqlExpressionValue|ClassInstance|MeasureScoreCalculator|"
                        + "MeasureSession|SubjectCql|MeasureAccumulator|MeasurePipeline|MeasureScorer"),
                List.of(
                        // Shows CQL values as the version does
                        "R4SupportingEvidenceExtension.java"),
                SOURCES.resolve("r4"),
                SOURCES.resolve("dstu3"));
    }

    /**
     * Membership always follows from the measure's scoring. Whoever needs what CQL returned takes that
     * stage's results, or reports supporting evidence.
     */
    @Test
    void scoringCannotBeTurnedOff() throws IOException {
        assertNoMatch(Pattern.compile("(?i)apply-?scoring|membership-?rules"), List.of(), mainSources());
    }

    /**
     * There is one {@link MeasureService} for every FHIR version, and for one measure as for many. What
     * a version needs belongs in its {@link MeasureVersion}.
     */
    @Test
    void thereIsOneServiceForEveryVersionAndNumberOfMeasures() throws IOException {
        assertNoMatch(
                Pattern.compile("(class|interface|record) (\\w*Multi\\w*Measure|\\w*Measure\\w*(Single|Multiple)"
                        + "|(R\\d|Dstu\\d)Measure(Service|Processor|Evaluator|Pipeline)\\b)"),
                List.of(),
                mainSources());
    }

    /**
     * A subject is taken through CQL, membership, functions and rows before the next one. To decide
     * membership in another place means that something runs out of order, and to collect CQL results by
     * subject that these are kept for the whole cohort.
     */
    @Test
    void oneSubjectIsEvaluatedAtATimeAndInOrder() throws IOException {
        assertNoMatch(Pattern.compile("SubjectMembership\\.classify\\("), List.of("MeasurePipeline.kt"), SOURCES, CORE);
        assertNoMatch(
                Pattern.compile("Map<String, ?(CqlEvaluationResult|MeasureCql|SubjectCql)>"), List.of(), SOURCES, CORE);
    }

    /** What is wrong with a measure is found before any subject is evaluated, and in one place. */
    @Test
    void measuresAreCheckedOnce() throws IOException {
        assertNoMatch(
                Pattern.compile("\\.(checkLibrary|check)\\("),
                List.of("MeasureSession.kt", "MeasurePipeline.kt", "MeasureChecks.kt"),
                SOURCES,
                CORE);
        assertNoMatch(
                Pattern.compile("\\b(getResultType\\(|resultType\\b)"), List.of("MeasureChecks.kt"), SOURCES, CORE);
    }

    private static Path[] mainSources() throws IOException {
        try (var directories = Files.list(Path.of(".."))) {
            var modules = directories
                    .flatMap(directory -> Stream.of("main", "commonMain", "jvmMain", "jsMain")
                            .map(sources -> directory.resolve("src").resolve(sources)))
                    .filter(Files::isDirectory)
                    .toArray(Path[]::new);
            assertTrue(modules.length > 1, "no other modules found");
            return modules;
        }
    }

    /** Checks the bodies of objects in the core, which exist once, unlike those of classes. */
    private static void assertNoMatchInObjects(Pattern forbidden) throws IOException {
        var body = Pattern.compile("(?m)^( *)[\\w ]*\\bobject\\b[^\\n=]*\\{\\n(.*?)^\\1\\}", Pattern.DOTALL);
        int objects = 0;
        try (Stream<Path> sources = Files.walk(CORE)) {
            for (var source :
                    sources.filter(file -> file.toString().endsWith(".kt")).toList()) {
                for (var match = body.matcher(String.join("\n", Files.readAllLines(source))); match.find(); ) {
                    objects++;
                    // Deeper lines are in functions, whose variables are their own
                    var members = "^" + match.group(1) + " {4}\\S.*";
                    match.group(2)
                            .lines()
                            .filter(line -> line.matches(members))
                            .forEach(line -> assertFalse(
                                    forbidden.matcher(line).find(), source.getFileName() + ": " + line.strip()));
                }
            }
        }
        assertTrue(objects > 0, "no objects found");
    }

    private static void assertNoMatch(Pattern forbidden, List<String> except, Path... directories) throws IOException {
        var found = new ArrayList<String>();
        var allowed = new HashSet<>(except);
        int files = 0;
        for (var directory : directories) {
            try (Stream<Path> sources = Files.walk(directory)) {
                for (var source : sources.filter(file -> file.toString().matches(".*\\.(java|kt)"))
                        .toList()) {
                    files++;
                    for (var line : Files.readAllLines(source)) {
                        if (forbidden.matcher(line).find()) {
                            var name = source.getFileName().toString();
                            allowed.remove(name);
                            if (!except.contains(name)) {
                                found.add(name + ": " + line.strip());
                            }
                        }
                    }
                }
            }
        }
        assertTrue(files > 0, "no sources found");
        assertEquals(List.of(), found);
        assertEquals(Set.of(), allowed, "these exceptions are no longer needed");
    }
}
