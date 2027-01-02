package org.opencds.cqf.fhir.cr.hapi.r4.plandefinition;

import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.rest.annotation.IdParam;
import ca.uhn.fhir.rest.annotation.Operation;
import ca.uhn.fhir.rest.annotation.OperationParam;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import ca.uhn.fhir.rest.server.exceptions.InternalErrorException;
import ca.uhn.fhir.rest.server.provider.ProviderConstants;
import java.util.List;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IPrimitiveType;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.PlanDefinition;
import org.hl7.fhir.r4.model.StringType;
import org.opencds.cqf.fhir.cr.hapi.common.DataRequirementsHelper;
import org.opencds.cqf.fhir.cr.hapi.common.IPlanDefinitionProcessorFactory;
import org.opencds.cqf.fhir.utility.monad.Eithers;

public class PlanDefinitionDataRequirementsProvider {
    private final IPlanDefinitionProcessorFactory planDefinitionProcessorFactory;
    private final FhirVersionEnum fhirVersion;

    public PlanDefinitionDataRequirementsProvider(IPlanDefinitionProcessorFactory planDefinitionProcessorFactory) {
        this.planDefinitionProcessorFactory = planDefinitionProcessorFactory;
        fhirVersion = FhirVersionEnum.R4;
    }

    @Operation(name = ProviderConstants.CR_OPERATION_DATAREQUIREMENTS, idempotent = true, type = PlanDefinition.class)
    public IBaseResource getDataRequirements(@IdParam IdType id, RequestDetails requestDetails)
            throws InternalErrorException, FHIRException {
        return planDefinitionProcessorFactory.create(requestDetails).dataRequirements(Eithers.forMiddle3(id), null);
    }

    /**
     * Type-level {@code $data-requirements} with at most one {@code url}, as before CRMI 3.0.0.
     *
     * @deprecated No longer bound to the operation: use {@link #getDataRequirementsForUrls}, which
     *     takes the same parameters and also several urls. Kept so that Java callers still compile.
     */
    @Deprecated
    public IBaseResource getDataRequirements(
            StringType id,
            IPrimitiveType<String> canonical,
            IPrimitiveType<String> url,
            StringType version,
            RequestDetails requestDetails)
            throws InternalErrorException, FHIRException {
        return getDataRequirementsForUrls(id, canonical, url == null ? null : List.of(url), version, requestDetails);
    }

    /**
     * Type-level {@code $data-requirements}, where {@code url} is 0..* (CRMI 3.0.0). With at most
     * one url it is the request it always was; with several it returns the aggregate data
     * requirements of all of them. See {@link DataRequirementsHelper}.
     */
    @Operation(name = ProviderConstants.CR_OPERATION_DATAREQUIREMENTS, idempotent = true, type = PlanDefinition.class)
    public IBaseResource getDataRequirementsForUrls(
            @OperationParam(name = "id") StringType id,
            @OperationParam(name = "canonical", typeName = "canonical") IPrimitiveType<String> canonical,
            @OperationParam(name = "url", typeName = "uri", max = OperationParam.MAX_UNLIMITED)
                    List<IPrimitiveType<String>> url,
            @OperationParam(name = "version") StringType version,
            RequestDetails requestDetails)
            throws InternalErrorException, FHIRException {
        var processor = planDefinitionProcessorFactory.create(requestDetails);
        return DataRequirementsHelper.typeLevel(
                fhirVersion,
                "PlanDefinition",
                id,
                canonical,
                url,
                version,
                artifact -> processor.dataRequirements(artifact, null));
    }
}
