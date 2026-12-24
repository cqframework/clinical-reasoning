package org.opencds.cqf.fhir.cr.measure.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.cql.engine.runtime.Boolean;

/** What a criteria result stands for. How populations relate is checked by {@code MeasurePipelineTest}. */
class SubjectMembershipTest {

    private final List<CqlExpressionValue> results = new ArrayList<>();

    private List<Object> items(Object returned) {
        var items = new ArrayList<>();
        SubjectMembership.criteriaItems(
                        "Encounter",
                        CqlExpressionValue.ofRaw("Criteria", returned, null),
                        new CqlEvaluationResult(results))
                .forEach(items::add);
        return items;
    }

    @Test
    void trueStandsForTheSubjectOfAnyType() {
        results.add(CqlExpressionValue.ofRaw("Patient", "the patient", null));
        results.add(CqlExpressionValue.ofRaw("Encounter", "the encounter", null));
        assertEquals(List.of("the encounter"), items(new Boolean(true)));
    }

    @Test
    void falseAndNullStandForNothing() {
        assertEquals(List.of(), items(new Boolean(false)));
        assertEquals(List.of(), items(null));
    }

    @Test
    void otherValuesStandForThemselves() {
        assertEquals(List.of("one"), items("one"));
        assertEquals(List.of("one", "one", "two"), items(List.of("one", "one", "two")));
    }

    @Test
    void trueNeedsTheSubjectsResource() {
        var error = assertThrows(NullPointerException.class, () -> items(new Boolean(true)));
        assertEquals("No result for the subject context: Encounter", error.getMessage());
    }
}
