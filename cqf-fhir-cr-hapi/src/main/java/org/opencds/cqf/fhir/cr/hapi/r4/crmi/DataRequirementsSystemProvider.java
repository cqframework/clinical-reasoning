package org.opencds.cqf.fhir.cr.hapi.r4.crmi;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.model.api.annotation.Description;
import ca.uhn.fhir.repository.IRepository;
import ca.uhn.fhir.rest.annotation.Operation;
import ca.uhn.fhir.rest.annotation.OperationParam;
import ca.uhn.fhir.rest.api.server.IRepositoryFactory;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import ca.uhn.fhir.rest.server.provider.ProviderConstants;
import ca.uhn.fhir.util.BundleUtil;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.hl7.fhir.instance.model.api.IBaseParameters;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IPrimitiveType;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.GraphDefinition;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.ImplementationGuide;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.Parameters.ParametersParameterComponent;
import org.hl7.fhir.r4.model.PlanDefinition;
import org.hl7.fhir.r4.model.Questionnaire;
import org.hl7.fhir.r4.model.ValueSet;
import org.opencds.cqf.fhir.cr.common.DataRequirementsAggregator;
import org.opencds.cqf.fhir.cr.hapi.common.IGraphDefinitionProcessorFactory;
import org.opencds.cqf.fhir.cr.hapi.common.IImplementationGuideProcessorFactory;
import org.opencds.cqf.fhir.cr.hapi.common.ILibraryProcessorFactory;
import org.opencds.cqf.fhir.cr.hapi.common.IPlanDefinitionProcessorFactory;
import org.opencds.cqf.fhir.cr.hapi.common.IQuestionnaireProcessorFactory;
import org.opencds.cqf.fhir.cr.hapi.common.IValueSetProcessorFactory;
import org.opencds.cqf.fhir.utility.Canonicals;
import org.opencds.cqf.fhir.utility.search.Searches;

/**
 * System-level {@code [base]/$data-requirements} (CRMI 3.0.0): the data requirements of the
 * artifacts named by {@code url}, of any supported type, aggregated into one module-definition
 * Library.
 *
 * <p>Each {@code url} is a canonical, optionally versioned ({@code url|version}), or a reference
 * such as {@code Library/example}. It is resolved among the types below and handed to that type's
 * processor, so each artifact is analyzed exactly as {@code [base]/{Type}/[id]/$data-requirements}
 * would analyze it.
 *
 * <p>Supported types: Library, PlanDefinition, Questionnaire, ValueSet, GraphDefinition and
 * ImplementationGuide. Measure keeps its own {@code Measure/[id]/$data-requirements} and is not
 * supported here yet.
 */
public class DataRequirementsSystemProvider {
    private static final Pattern REFERENCE = Pattern.compile("^([A-Z][A-Za-z]+)/([A-Za-z0-9\\-.]{1,64})$");

    @FunctionalInterface
    private interface ArtifactDataRequirements {
        IBaseResource apply(RequestDetails requestDetails, IBaseResource artifact, IBaseParameters parameters);
    }

    private record ArtifactType(
            Class<? extends IBaseResource> resourceClass, ArtifactDataRequirements dataRequirements) {}

    private final IRepositoryFactory repositoryFactory;
    private final Map<String, ArtifactType> artifactTypes = new LinkedHashMap<>();
    private final FhirContext fhirContext = FhirContext.forR4Cached();

    public DataRequirementsSystemProvider(
            IRepositoryFactory repositoryFactory,
            ILibraryProcessorFactory libraryProcessorFactory,
            IPlanDefinitionProcessorFactory planDefinitionProcessorFactory,
            IQuestionnaireProcessorFactory questionnaireProcessorFactory,
            IValueSetProcessorFactory valueSetProcessorFactory,
            IGraphDefinitionProcessorFactory graphDefinitionProcessorFactory,
            IImplementationGuideProcessorFactory implementationGuideProcessorFactory) {
        this.repositoryFactory = repositoryFactory;
        artifactTypes.put(
                "Library",
                new ArtifactType(
                        Library.class,
                        (rd, a, p) -> libraryProcessorFactory.create(rd).dataRequirements(a, p)));
        artifactTypes.put(
                "PlanDefinition",
                new ArtifactType(
                        PlanDefinition.class,
                        (rd, a, p) -> planDefinitionProcessorFactory.create(rd).dataRequirements(a, p)));
        artifactTypes.put(
                "Questionnaire",
                new ArtifactType(
                        Questionnaire.class,
                        (rd, a, p) -> questionnaireProcessorFactory.create(rd).dataRequirements(a, p)));
        artifactTypes.put(
                "ValueSet",
                new ArtifactType(
                        ValueSet.class,
                        (rd, a, p) -> valueSetProcessorFactory.create(rd).dataRequirements(a, p)));
        artifactTypes.put(
                "GraphDefinition",
                new ArtifactType(
                        GraphDefinition.class,
                        (rd, a, p) -> graphDefinitionProcessorFactory.create(rd).dataRequirements(a, p)));
        artifactTypes.put(
                "ImplementationGuide",
                new ArtifactType(
                        ImplementationGuide.class,
                        (rd, a, p) ->
                                implementationGuideProcessorFactory.create(rd).dataRequirements(a, p)));
    }

    /**
     * Implements the CRMI <a href="https://hl7.org/fhir/uv/crmi/3.0.0-202701-ballot/en/OperationDefinition-crmi-data-requirements.html">$data-requirements</a>
     * operation at the system level.
     *
     * @param url the artifacts: canonicals, optionally versioned ({@code url|version}), or references
     *     such as {@code Library/example}. At least one is required.
     * @param artifactEndpointConfiguration configuration information to resolve canonical artifacts.
     *     Each element contains parts: artifactRoute, endpointUri, endpoint.
     * @param requestDetails the details (such as tenant) of this request. Usually autopopulated by HAPI.
     * @return a module-definition Library with the aggregate data requirements of the artifacts
     */
    @Operation(name = ProviderConstants.CR_OPERATION_DATAREQUIREMENTS, idempotent = true)
    @Description(
            shortDefinition = ProviderConstants.CR_OPERATION_DATAREQUIREMENTS,
            value = "The aggregate data requirements of one or more artifacts")
    public IBaseResource getDataRequirements(
            @OperationParam(name = "url", typeName = "uri", max = OperationParam.MAX_UNLIMITED)
                    List<IPrimitiveType<String>> url,
            @OperationParam(name = "artifactEndpointConfiguration", max = OperationParam.MAX_UNLIMITED)
                    List<ParametersParameterComponent> artifactEndpointConfiguration,
            RequestDetails requestDetails) {
        var urls = url == null
                ? List.<String>of()
                : url.stream()
                        .filter(Objects::nonNull)
                        .map(IPrimitiveType::getValue)
                        .filter(Objects::nonNull)
                        .toList();
        if (urls.isEmpty()) {
            throw new InvalidRequestException(
                    "At least one url is required when $data-requirements is invoked at the system level");
        }

        var repository = repositoryFactory.create(requestDetails);
        var parameters = buildParameters(artifactEndpointConfiguration);
        var results = new ArrayList<IBaseResource>();
        for (var u : urls) {
            var artifact = resolve(repository, u);
            var type = artifactTypes.get(artifact.fhirType());
            results.add(type.dataRequirements().apply(requestDetails, artifact, parameters));
        }
        return DataRequirementsAggregator.aggregate(fhirContext, results);
    }

    private IBaseResource resolve(IRepository repository, String url) {
        var reference = REFERENCE.matcher(url);
        if (reference.matches() && artifactTypes.containsKey(reference.group(1))) {
            var type = artifactTypes.get(reference.group(1));
            return repository.read(type.resourceClass(), new IdType(reference.group(1), reference.group(2)));
        }

        var matches = new ArrayList<IBaseResource>();
        for (var type : artifactTypes.values()) {
            var bundle = repository.search(Bundle.class, type.resourceClass(), Searches.byCanonical(url));
            var found = BundleUtil.toListOfResources(fhirContext, bundle);
            if (!found.isEmpty()) {
                // The first match of a type, as the type-level operation resolves a canonical
                matches.add(found.get(0));
            }
        }

        if (matches.size() > 1) {
            throw new InvalidRequestException("The url %s matches more than one artifact: %s"
                    .formatted(
                            url,
                            matches.stream()
                                    .map(r -> r.getIdElement()
                                            .toUnqualifiedVersionless()
                                            .getValue())
                                    .toList()));
        }
        if (matches.isEmpty()) {
            var type = resourceTypeOf(url);
            if (type != null && !artifactTypes.containsKey(type)) {
                throw new InvalidRequestException(
                        "%s is not supported by system-level $data-requirements (url %s). Supported types: %s"
                                .formatted(type, url, String.join(", ", artifactTypes.keySet())));
            }
            throw new ResourceNotFoundException("No artifact found for url %s".formatted(url));
        }
        return matches.get(0);
    }

    /** The resource type a url names, when it names a FHIR resource type at all. */
    private String resourceTypeOf(String url) {
        try {
            var type = Canonicals.getResourceType(url);
            return type != null && fhirContext.getResourceTypes().contains(type) ? type : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private IBaseParameters buildParameters(List<ParametersParameterComponent> artifactEndpointConfiguration) {
        if (artifactEndpointConfiguration == null || artifactEndpointConfiguration.isEmpty()) {
            return null;
        }
        var parameters = new Parameters();
        artifactEndpointConfiguration.forEach(parameters::addParameter);
        return parameters;
    }
}
