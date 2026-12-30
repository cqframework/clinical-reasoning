package org.opencds.cqf.fhir.cr.measure.r4;

import static org.opencds.cqf.fhir.cr.measure.core.r4.utils.R4MeasureServiceUtils.getFullUrl;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Bundle.BundleType;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.Parameters;
import org.opencds.cqf.fhir.utility.builder.BundleBuilder;

/** The response of {@code $evaluate}. */
public final class R4MeasureReportBundles {

    private R4MeasureReportBundles() {}

    /** One bundle for each subject, with its reports in their order. */
    public static Parameters bySubject(List<MeasureReport> reports, String serverBase) {
        var parameters = new Parameters();
        Map<String, Bundle> bundles = new HashMap<>();
        for (var report : reports) {
            bundles.computeIfAbsent(report.getSubject().getReference(), subject -> {
                        Bundle created = new BundleBuilder<>(Bundle.class)
                                .withType(BundleType.SEARCHSET.toString())
                                .build();
                        parameters.addParameter().setName("return").setResource(created);
                        return created;
                    })
                    .addEntry()
                    .setResource(report)
                    .setFullUrl(getFullUrl(serverBase, report));
        }
        return parameters;
    }
}
