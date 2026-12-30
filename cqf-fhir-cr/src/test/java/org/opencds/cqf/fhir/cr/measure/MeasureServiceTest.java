package org.opencds.cqf.fhir.cr.measure;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.repository.IRepository;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.util.BundleUtil;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.hl7.fhir.instance.model.api.IBaseBundle;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.core.dstu3.Dstu3MeasureVersion;
import org.opencds.cqf.fhir.cr.measure.core.r4.R4MeasureVersion;
import org.opencds.cqf.fhir.utility.repository.ig.IgRepository;
import org.opencds.cqf.fhir.utility.search.Searches;

/** What the service does in the same way for every FHIR version. */
class MeasureServiceTest {

    @TempDir
    private Path root;

    static Stream<Arguments> versions() {
        return Stream.of(
                Arguments.of(FhirContext.forDstu3Cached(), new Dstu3MeasureVersion()),
                Arguments.of(FhirContext.forR4Cached(), new R4MeasureVersion()));
    }

    @ParameterizedTest
    @MethodSource("versions")
    void theSearchParameterIsCreatedOnce(FhirContext context, MeasureVersion<?, ?> version) {
        // This repository honors If-None-Exist, so the second call finds the first copy
        var repository = new IgRepository(context, root);
        var service = new MeasureService<>(version, repository, MeasureEvaluationOptions.defaultOptions());

        service.ensureSupplementalDataSearchParameter();
        service.ensureSupplementalDataSearchParameter();

        assertEquals(1, searchParameters(repository));
    }

    @ParameterizedTest
    @MethodSource("versions")
    void severalSearchParametersDoNotStopEvaluation(FhirContext context, MeasureVersion<?, ?> version) {
        // If-None-Exist matching more than one resource is a 412. The parameter exists, so carry on
        var repository = new IgRepository(context, root);
        for (var id : List.of("sde-1", "sde-2")) {
            var copy = context.newTerser().clone(version.supplementalDataSearchParameter());
            copy.setId(id);
            repository.create(copy, Map.of());
        }
        var service = new MeasureService<>(version, repository, MeasureEvaluationOptions.defaultOptions());

        assertDoesNotThrow(service::ensureSupplementalDataSearchParameter);

        assertEquals(2, searchParameters(repository));
    }

    @ParameterizedTest
    @MethodSource("versions")
    void theOptionDecidesWhetherTheSearchParameterIsCreated(FhirContext context, MeasureVersion<?, ?> version) {
        var repository = new IgRepository(context, root);
        var options = MeasureEvaluationOptions.defaultOptions();
        var service = new MeasureService<>(version, repository, options);
        var nothing = MeasureRequest.forMeasures(List.of()).build();

        options.setEnsureSearchParameters(false);
        assertThrows(InvalidRequestException.class, () -> service.evaluate(nothing));
        assertEquals(0, searchParameters(repository));

        options.setEnsureSearchParameters(true);
        assertThrows(InvalidRequestException.class, () -> service.evaluate(nothing));
        assertEquals(1, searchParameters(repository));
    }

    @SuppressWarnings("unchecked")
    private static int searchParameters(IRepository repository) {
        var context = repository.fhirContext();
        var bundleType =
                (Class<IBaseBundle>) context.getResourceDefinition("Bundle").getImplementingClass();
        var type = (Class<IBaseResource>)
                context.getResourceDefinition("SearchParameter").getImplementingClass();
        return BundleUtil.toListOfResources(context, repository.search(bundleType, type, Searches.ALL))
                .size();
    }
}
