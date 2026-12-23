package org.opencds.cqf.fhir.cr.measure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Serializable;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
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

    /** Results on a definition would tie the evaluation of all members together in memory. */
    @ParameterizedTest
    @ValueSource(
            classes = {
                MeasureDef.class,
                GroupDef.class,
                PopulationDef.class,
                StratifierDef.class,
                StratifierComponentDef.class,
                SdeDef.class,
                SupportingEvidenceDef.class
            })
    void definitionsDoNotChange(Class<?> definition) {
        assertTrue(Modifier.isFinal(definition.getModifiers()), "can be extended");
        assertTrue(Serializable.class.isAssignableFrom(definition), "cannot be sent to another process");
        for (var field : definition.getDeclaredFields()) {
            assertTrue(Modifier.isFinal(field.getModifiers()), field + " can be reassigned");
        }
        for (var method : definition.getDeclaredMethods()) {
            assertFalse(
                    Modifier.isPublic(method.getModifiers()) && method.getReturnType() == void.class,
                    method + " can only be there to change it");
        }
    }

    /** A FHIR version is mapped to the definitions at the start, and from the scores at the end. */
    @Test
    void theCoreHasNoFhirVersion() throws IOException {
        assertNoMatch(
                Pattern.compile("org\\.hl7\\.fhir\\.(dstu\\d|r\\d)|cr\\.measure\\.(dstu3|r4)|"
                        + "(for|convertToFhir)(Dstu3|R4)|FhirVersionEnum\\.(DSTU|R\\d)"),
                "common",
                "pipeline");
    }

    /** Whatever is counted, compared or scored is the same for every version, and so comes earlier. */
    @Test
    void reportBuildersOnlyMap() throws IOException {
        var builders = List.of(
                "r4/R4MeasureReportBuilder.java",
                "r4/R4MeasureReportBuilderContext.java",
                "r4/R4StratifierBuilder.java",
                "dstu3/Dstu3MeasureReportBuilder.java");
        assertNoMatch(
                Pattern.compile("CqlEvaluationResult|CqlExpressionValue|ClassInstance|MeasureScoreCalculator|"
                        + "MeasureSession|CompositeEvaluationResults|MeasureAccumulator|MeasurePipeline|MeasureScorer"),
                builders.toArray(String[]::new));
    }

    /**
     * Membership always follows from the measure's scoring. Whoever needs what CQL returned takes that
     * stage's results, or reports supporting evidence.
     */
    @Test
    void scoringCannotBeTurnedOff() throws IOException {
        assertNoMatch(Pattern.compile("(?i)apply-?scoring"), "");
    }

    private static void assertNoMatch(Pattern forbidden, String... paths) throws IOException {
        var found = new ArrayList<String>();
        int files = 0;
        for (var path : paths) {
            try (Stream<Path> sources = Files.walk(SOURCES.resolve(path))) {
                for (var source : sources.filter(file -> file.toString().endsWith(".java"))
                        .toList()) {
                    files++;
                    for (var line : Files.readAllLines(source)) {
                        if (forbidden.matcher(line).find()) {
                            found.add(source.getFileName() + ": " + line.strip());
                        }
                    }
                }
            }
        }
        assertTrue(files > 0, "no sources found");
        assertEquals(List.of(), found);
    }
}
