package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Optional;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DecimalType;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.Quantity;
import org.hl7.fhir.r4.model.Range;
import org.hl7.fhir.r4.model.RelatedArtifact;
import org.hl7.fhir.r4.model.StringType;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.cr.measure.common.ComponentDef;
import org.opencds.cqf.fhir.cr.measure.common.CompositeMeasureScoring;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring;
import org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants;

/**
 * Phase 1 coverage for composite-measure resolution in {@link R4MeasureDefBuilder}: the builder
 * parses a composite {@link Measure} into a composite {@link MeasureDef} with its component
 * definitions (canonical, group id, weight, score range) and composite scoring method. End-to-end
 * evaluation is still rejected upstream (orchestration is a later phase); this test exercises the
 * def builder directly.
 */
class R4CompositeMeasureDefBuilderTest {

    private static final String COMPOSITE_SCORING_SYSTEM =
            "http://terminology.hl7.org/CodeSystem/composite-measure-scoring";

    private final FhirContext fhirContext = FhirContext.forCached(FhirVersionEnum.R4);

    @Test
    void parsesWeightedCompositeFromFixture() {
        var measure =
                parseMeasure("CompositeComponentEvaluation/input/resources/measure/CompositeWeightedExample.json");

        MeasureDef def = new R4MeasureDefBuilder().build(measure);

        assertTrue(def.isComposite());
        assertEquals(CompositeMeasureScoring.WEIGHTED, def.compositeScoring());
        assertEquals(MeasureScoring.COMPOSITE, def.groups().get(0).measureScoring());

        assertEquals(2, def.components().size());

        ComponentDef a = componentByCanonical(def, "http://example.com/Measure/CompositeComponentA");
        assertEquals(0.4, a.weight());
        assertNull(a.groupId());
        assertFalse(a.hasScoreRange());

        ComponentDef b = componentByCanonical(def, "http://example.com/Measure/CompositeComponentB");
        assertEquals(0.6, b.weight());
        assertNull(b.groupId());
        assertFalse(b.hasScoreRange());
    }

    @Test
    void parsesWeightScoreRangeAndGroupId() {
        var measure = new Measure();
        measure.setId("CompositeScoreRangeExample");
        measure.setUrl("http://example.com/Measure/CompositeScoreRangeExample");
        measure.setCompositeScoring(compositeScoringConcept("weighted"));

        var group = measure.addGroup();
        // Component with a score range and a group id (e.g. a ratio component selecting one group).
        var ra = new RelatedArtifact()
                .setType(RelatedArtifact.RelatedArtifactType.COMPOSEDOF)
                .setResource("http://example.com/Measure/RateComponent");
        ra.addExtension(new Extension(MeasureConstants.CQM_WEIGHT_EXT_URL, new DecimalType("0.3")));
        ra.addExtension(new Extension(MeasureConstants.CQM_GROUP_ID_EXT_URL, new StringType("group-2")));
        var range = new Range()
                .setLow((Quantity) new Quantity().setValue(0).setUnit("per 1,000 patient-months"))
                .setHigh((Quantity) new Quantity().setValue(100).setUnit("per 1,000 patient-months"));
        ra.addExtension(new Extension(MeasureConstants.CQM_SCORE_RANGE_EXT_URL, range));
        group.addExtension(new Extension(MeasureConstants.CQM_COMPONENT_EXT_URL, ra));

        MeasureDef def = new R4MeasureDefBuilder().build(measure);

        assertTrue(def.isComposite());
        assertEquals(1, def.components().size());
        ComponentDef c = def.components().get(0);
        assertEquals("http://example.com/Measure/RateComponent", c.canonical());
        assertEquals("group-2", c.groupId());
        assertEquals(0.3, c.weight());
        assertTrue(c.hasScoreRange());
        assertEquals(0.0, c.scoreRangeLow());
        assertEquals(100.0, c.scoreRangeHigh());
        assertEquals("per 1,000 patient-months", c.scoreRangeUnit());
    }

    @Test
    void defaultsComponentWeightToOne() {
        var measure = new Measure();
        measure.setId("CompositeDefaultWeight");
        measure.setUrl("http://example.com/Measure/CompositeDefaultWeight");
        measure.setCompositeScoring(compositeScoringConcept("all-or-nothing"));
        var group = measure.addGroup();
        var ra = new RelatedArtifact()
                .setType(RelatedArtifact.RelatedArtifactType.COMPOSEDOF)
                .setResource("http://example.com/Measure/SomeComponent");
        group.addExtension(new Extension(MeasureConstants.CQM_COMPONENT_EXT_URL, ra));

        MeasureDef def = new R4MeasureDefBuilder().build(measure);

        assertEquals(CompositeMeasureScoring.ALL_OR_NOTHING, def.compositeScoring());
        assertEquals(1.0, def.components().get(0).weight());
    }

    @Test
    void fallsBackToMeasureLevelRelatedArtifactWhenNoGroupComponents() {
        var measure = new Measure();
        measure.setId("CompositeMeasureLevelComponents");
        measure.setUrl("http://example.com/Measure/CompositeMeasureLevelComponents");
        measure.setCompositeScoring(compositeScoringConcept("opportunity"));
        measure.addGroup(); // group present but carries no cqm-component extensions
        measure.addRelatedArtifact(new RelatedArtifact()
                .setType(RelatedArtifact.RelatedArtifactType.COMPOSEDOF)
                .setResource("http://example.com/Measure/MeasureLevelComponent"));

        MeasureDef def = new R4MeasureDefBuilder().build(measure);

        assertEquals(CompositeMeasureScoring.OPPORTUNITY, def.compositeScoring());
        assertEquals(1, def.components().size());
        assertEquals(
                "http://example.com/Measure/MeasureLevelComponent",
                def.components().get(0).canonical());
    }

    @Test
    void nonCompositeMeasureIsNotComposite() {
        var measure = parseMeasure("CompositeComponentEvaluation/input/resources/measure/CompositeComponentA.json");

        MeasureDef def = new R4MeasureDefBuilder().build(measure);

        assertFalse(def.isComposite());
        assertNull(def.compositeScoring());
        assertTrue(def.components().isEmpty());
    }

    @Test
    void rejectsUnknownCompositeScoringCode() {
        var measure = new Measure();
        measure.setId("CompositeBadCode");
        measure.setUrl("http://example.com/Measure/CompositeBadCode");
        measure.setCompositeScoring(compositeScoringConcept("not-a-real-method"));
        measure.addGroup();

        assertThrows(InvalidRequestException.class, () -> new R4MeasureDefBuilder().build(measure));
    }

    private static CodeableConcept compositeScoringConcept(String code) {
        return new CodeableConcept()
                .addCoding(new Coding().setSystem(COMPOSITE_SCORING_SYSTEM).setCode(code));
    }

    private static ComponentDef componentByCanonical(MeasureDef def, String canonical) {
        Optional<ComponentDef> match = def.components().stream()
                .filter(c -> canonical.equals(c.canonical()))
                .findFirst();
        return match.orElseThrow(() -> new AssertionError("No component with canonical: " + canonical));
    }

    private Measure parseMeasure(String classpathRelativeToR4Package) {
        try (InputStream is = getClass().getResourceAsStream(classpathRelativeToR4Package)) {
            if (is == null) {
                throw new AssertionError("Resource not found on classpath: " + classpathRelativeToR4Package);
            }
            return fhirContext.newJsonParser().parseResource(Measure.class, is);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
