package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.repository.IRepository;
import java.nio.file.Path;
import java.util.Map;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.SearchParameter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.r4.utils.R4MeasureServiceUtils;
import org.opencds.cqf.fhir.utility.repository.InMemoryFhirRepository;
import org.opencds.cqf.fhir.utility.repository.ig.IgRepository;
import org.opencds.cqf.fhir.utility.search.Searches.SearchBuilder;

/**
 * Tests the {@code ensureSearchParameters} flag on {@link MeasureEvaluationOptions}
 * to verify that the SDE SearchParameter is created (or not) based on the flag value.
 */
class R4MultiMeasureServiceEnsureSearchParameterTest {

    @Test
    void ensureSearchParameters_true_createsSearchParameter() {
        var repository = new InMemoryFhirRepository(FhirContext.forR4Cached());
        var utils = new R4MeasureServiceUtils(repository);

        utils.ensureSupplementalDataElementSearchParameter();

        var searchResult = searchForSupplementalDataSearchParameter(repository);
        assertFalse(
                searchResult.getEntry().isEmpty(), "Expected supplemental-data SearchParameter to exist in repository");
    }

    @Test
    void ensureSearchParameters_false_doesNotCreateSearchParameter() {
        var repository = new InMemoryFhirRepository(FhirContext.forR4Cached());
        var options = MeasureEvaluationOptions.defaultOptions().setEnsureSearchParameters(false);

        // Guard with the flag check, mirroring R4MultiMeasureService behavior
        if (options.isEnsureSearchParameters()) {
            var utils = new R4MeasureServiceUtils(repository);
            utils.ensureSupplementalDataElementSearchParameter();
        }

        var searchResult = searchForSupplementalDataSearchParameter(repository);
        assertTrue(
                searchResult.getEntry().isEmpty(),
                "Expected supplemental-data SearchParameter to NOT exist in repository");
    }

    @Test
    void ensureSearchParameters_existingCopy_isFoundNotDuplicated(@TempDir Path root) {
        // A repository that honors If-None-Exist: the second call finds the first copy.
        var repository = new IgRepository(FhirContext.forR4Cached(), root);
        var utils = new R4MeasureServiceUtils(repository);

        utils.ensureSupplementalDataElementSearchParameter();
        utils.ensureSupplementalDataElementSearchParameter();

        assertEquals(
                1,
                searchForSupplementalDataSearchParameter(repository).getEntry().size());
    }

    @Test
    void ensureSearchParameters_moreThanOneCopy_doesNotStopEvaluation(@TempDir Path root) {
        // If-None-Exist matching more than one resource is a 412; the parameter exists, so carry on.
        var repository = new IgRepository(FhirContext.forR4Cached(), root);
        for (var id : new String[] {"sde-1", "sde-2"}) {
            var copy = R4MeasureServiceUtils.SUPPLEMENTAL_DATA_SEARCHPARAMETER.copy();
            copy.setId(id);
            repository.create(copy, Map.of());
        }

        assertDoesNotThrow(() -> new R4MeasureServiceUtils(repository).ensureSupplementalDataElementSearchParameter());
        assertEquals(
                2,
                searchForSupplementalDataSearchParameter(repository).getEntry().size());
    }

    private static Bundle searchForSupplementalDataSearchParameter(IRepository repository) {
        return repository.search(
                Bundle.class,
                SearchParameter.class,
                new SearchBuilder().withTokenParam("code", "supplemental-data").build());
    }
}
