package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import ca.uhn.fhir.context.FhirContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.function.Function;
import java.util.stream.StreamSupport;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.MeasureReport;
import org.opencds.cqf.fhir.cr.measure.r4.R4MultiMeasureService.SummaryDefs;

/**
 * Evaluates both with every subject's results kept, which tests assert on, and as the operations do,
 * keeping only totals, and requires the same reports.
 */
final class SummaryParity {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String UUID = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    private SummaryParity() {}

    static <T> T check(Function<SummaryDefs, T> evaluate, Function<T, List<MeasureReport>> reports) {
        T withSubjects;
        try {
            withSubjects = evaluate.apply(SummaryDefs.SUBJECTS);
        } catch (RuntimeException expected) {
            var actual = assertThrows(expected.getClass(), () -> evaluate.apply(SummaryDefs.TOTALS));
            assertEquals(expected.getMessage(), actual.getMessage());
            throw expected;
        }
        assertEquals(
                canonical(reports.apply(withSubjects)),
                canonical(reports.apply(evaluate.apply(SummaryDefs.TOTALS))),
                "the report made from totals differs");
        return withSubjects;
    }

    static List<MeasureReport> reportsIn(MeasureDefAndR4ParametersWithMeasureReports evaluation) {
        return evaluation.parameters().getParameter().stream()
                .flatMap(parameter -> ((Bundle) parameter.getResource()).getEntry().stream())
                .map(entry -> (MeasureReport) entry.getResource())
                .toList();
    }

    /** The reports without generated ids and dates, and with every array sorted. */
    static List<String> canonical(List<MeasureReport> reports) {
        var parser = FhirContext.forR4Cached().newJsonParser();
        return reports.stream()
                .map(report -> {
                    try {
                        var json = parser.encodeResourceToString(report)
                                .replaceAll(UUID, "uuid")
                                // CQL can put the time of evaluation in the resources it creates
                                .replaceAll("T\\d\\d:\\d\\d:\\d\\d\\.\\d+", "Ttime")
                                // numbered in the order in which subjects were evaluated
                                .replaceAll("\"id\":\"error-\\d+\"", "\"id\":\"error\"");
                        var tree = (ObjectNode) MAPPER.readTree(json);
                        tree.remove("date");
                        return sorted(tree).toString();
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                })
                .toList();
    }

    private static JsonNode sorted(JsonNode node) {
        if (node.isObject()) {
            var result = MAPPER.createObjectNode();
            node.fieldNames().forEachRemaining(name -> result.set(name, sorted(node.get(name))));
            return result;
        }
        if (node.isArray()) {
            var result = MAPPER.createArrayNode();
            StreamSupport.stream(node.spliterator(), false)
                    .map(SummaryParity::sorted)
                    .sorted(java.util.Comparator.comparing(JsonNode::toString))
                    .forEach(result::add);
            return result;
        }
        return node;
    }
}
