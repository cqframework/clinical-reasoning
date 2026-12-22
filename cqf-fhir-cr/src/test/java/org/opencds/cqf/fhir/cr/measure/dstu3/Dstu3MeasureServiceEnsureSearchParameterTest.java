package org.opencds.cqf.fhir.cr.measure.dstu3;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import ca.uhn.fhir.context.FhirContext;
import java.nio.file.Path;
import java.util.Map;
import org.hl7.fhir.dstu3.model.Bundle;
import org.hl7.fhir.dstu3.model.SearchParameter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.utility.repository.ig.IgRepository;
import org.opencds.cqf.fhir.utility.search.Searches.SearchBuilder;

/** The supplemental-data SearchParameter on DSTU3: created once, and copies already there do not stop evaluation. */
class Dstu3MeasureServiceEnsureSearchParameterTest {

    @Test
    void existingCopy_isFoundNotDuplicated(@TempDir Path root) {
        var repository = new IgRepository(FhirContext.forDstu3Cached(), root);
        var service = new Dstu3MeasureService(repository, MeasureEvaluationOptions.defaultOptions());

        service.ensureSupplementalDataElementSearchParameter();
        service.ensureSupplementalDataElementSearchParameter();

        assertEquals(1, copies(repository));
    }

    @Test
    void moreThanOneCopy_doesNotStopEvaluation(@TempDir Path root) {
        // If-None-Exist matching more than one resource is a 412; the parameter exists, so carry on.
        var repository = new IgRepository(FhirContext.forDstu3Cached(), root);
        for (var id : new String[] {"sde-1", "sde-2"}) {
            var copy = Dstu3MeasureService.SUPPLEMENTAL_DATA_SEARCHPARAMETER.copy();
            copy.setId(id);
            repository.create(copy, Map.of());
        }

        var service = new Dstu3MeasureService(repository, MeasureEvaluationOptions.defaultOptions());
        assertDoesNotThrow(service::ensureSupplementalDataElementSearchParameter);
        assertEquals(2, copies(repository));
    }

    private static int copies(IgRepository repository) {
        return repository
                .search(
                        Bundle.class,
                        SearchParameter.class,
                        new SearchBuilder()
                                .withTokenParam("code", "supplemental-data")
                                .build())
                .getEntry()
                .size();
    }
}
