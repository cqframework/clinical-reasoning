package org.opencds.cqf.fhir.benchmark.measure.synthetic;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.model.api.IQueryParameterType;
import com.google.common.collect.Multimap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.hl7.fhir.instance.model.api.IBaseBundle;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Patient;
import org.opencds.cqf.fhir.utility.repository.InMemoryFhirRepository;

/**
 * An in-memory repository over many member charts that answers compartment searches from that
 * member's chart alone, as an indexed server would. A plain {@link InMemoryFhirRepository} scans
 * every member's resources on each search, and that scan would swamp what is being measured.
 * <p>
 * Counts chart searches, which is a noise-free measure of how much retrieving an evaluation did.
 */
public class SyntheticRepository extends InMemoryFhirRepository {

    private static final String COMPARTMENT_HEADER = "X-FHIR-Compartment";

    private final Map<String, InMemoryFhirRepository> charts = new HashMap<>();
    private long chartSearches;

    public SyntheticRepository(Bundle knowledge, List<Bundle> memberCharts) {
        super(FhirContext.forR4Cached(), knowledge);
        for (Bundle chart : memberCharts) {
            var patient = (Patient) chart.getEntryFirstRep().getResource();
            update(patient);
            charts.put(
                    "Patient/" + patient.getIdElement().getIdPart(), new InMemoryFhirRepository(fhirContext(), chart));
        }
    }

    public long chartSearches() {
        return chartSearches;
    }

    @Override
    public <B extends IBaseBundle, T extends IBaseResource> B search(
            Class<B> bundleType,
            Class<T> resourceType,
            Multimap<String, List<IQueryParameterType>> searchParameters,
            Map<String, String> headers) {
        var chart = headers == null ? null : charts.get(headers.get(COMPARTMENT_HEADER));
        if (chart == null) {
            return super.search(bundleType, resourceType, searchParameters, headers);
        }
        chartSearches++;
        return chart.search(bundleType, resourceType, searchParameters, headers);
    }
}
