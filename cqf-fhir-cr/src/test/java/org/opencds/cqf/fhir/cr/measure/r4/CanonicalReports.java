package org.opencds.cqf.fhir.cr.measure.r4;

import ca.uhn.fhir.context.FhirContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.hl7.fhir.r4.model.MeasureReport;

/** Reports in a form that can be compared: without what differs between runs of the same evaluation. */
final class CanonicalReports {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String UUID = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    private CanonicalReports() {}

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
                    .map(CanonicalReports::sorted)
                    .sorted(java.util.Comparator.comparing(JsonNode::toString))
                    .forEach(result::add);
            return result;
        }
        return node;
    }
}
