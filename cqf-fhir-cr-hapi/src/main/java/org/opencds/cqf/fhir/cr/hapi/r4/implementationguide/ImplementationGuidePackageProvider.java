package org.opencds.cqf.fhir.cr.hapi.r4.implementationguide;

import static org.opencds.cqf.fhir.cr.hapi.common.CanonicalHelper.getCanonicalType;
import static org.opencds.cqf.fhir.cr.hapi.common.CrExceptionTranslator.execute;
import static org.opencds.cqf.fhir.cr.hapi.common.IdHelper.getIdType;
import static org.opencds.cqf.fhir.utility.EndpointHelper.getEndpoint;
import static org.opencds.cqf.fhir.utility.PackageHelper.packageParameters;

import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.rest.annotation.IdParam;
import ca.uhn.fhir.rest.annotation.Operation;
import ca.uhn.fhir.rest.annotation.OperationParam;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import ca.uhn.fhir.rest.server.exceptions.InternalErrorException;
import ca.uhn.fhir.rest.server.provider.ProviderConstants;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.instance.model.api.IPrimitiveType;
import org.hl7.fhir.r4.model.BooleanType;
import org.hl7.fhir.r4.model.Endpoint;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.ImplementationGuide;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.Parameters.ParametersParameterComponent;
import org.hl7.fhir.r4.model.StringType;
import org.opencds.cqf.fhir.cr.hapi.common.AsyncOperationHelper;
import org.opencds.cqf.fhir.cr.hapi.common.IImplementationGuideProcessorFactory;
import org.opencds.cqf.fhir.utility.monad.Eithers;

public class ImplementationGuidePackageProvider {
    private final IImplementationGuideProcessorFactory implementationGuideProcessorFactory;
    private final AsyncOperationHelper asyncHelper;
    private final FhirVersionEnum fhirVersion;

    public ImplementationGuidePackageProvider(
            IImplementationGuideProcessorFactory implementationGuideProcessorFactory) {
        this(implementationGuideProcessorFactory, AsyncOperationHelper.disabled());
    }

    public ImplementationGuidePackageProvider(
            IImplementationGuideProcessorFactory implementationGuideProcessorFactory,
            AsyncOperationHelper asyncHelper) {
        this.implementationGuideProcessorFactory = implementationGuideProcessorFactory;
        this.asyncHelper = asyncHelper;
        fhirVersion = FhirVersionEnum.R4;
    }

    /**
     * Implements a $package operation following the <a href="https://build.fhir.org/ig/HL7/crmi-ig/branches/master/packaging.html">CRMI IG</a>.
     *
     * <p>Honors the FHIR Asynchronous Request Pattern: when the request carries
     * {@code Prefer: respond-async} the operation returns {@code 202 Accepted} with a
     * {@code Content-Location} header and runs in the background; otherwise it responds synchronously.
     *
     * @param id the id of the Resource.
     * @param terminologyEndpoint the FHIR {@link Endpoint} Endpoint resource or url to use to access terminology (i.e. valuesets, codesystems, naming systems, concept maps, and membership testing) referenced by the Resource. If no terminology endpoint is supplied, the evaluation will attempt to use the server on which the operation is being performed as the terminology server.
     * @param usePut the boolean value to determine if the Bundle returned uses PUT or POST request methods.  Defaults to false.
     * @param requestDetails the details (such as tenant) of this request. Usually autopopulated by HAPI.
     * @return a Bundle containing the ValueSet and all related CodeSystem and ValueSet resources
     */
    @Operation(
            name = ProviderConstants.CR_OPERATION_PACKAGE,
            idempotent = true,
            type = ImplementationGuide.class,
            manualResponse = true)
    public void packageImplementationGuide(
            @IdParam IdType id,
            @OperationParam(name = "terminologyEndpoint") ParametersParameterComponent terminologyEndpoint,
            @OperationParam(name = "usePut") BooleanType usePut,
            RequestDetails requestDetails)
            throws InternalErrorException, FHIRException {
        asyncHelper.executeOrRespondAsync(
                requestDetails,
                rd -> execute(() -> implementationGuideProcessorFactory
                        .create(rd)
                        .packageImplementationGuide(
                                Eithers.forMiddle3(id),
                                packageParameters(
                                        fhirVersion,
                                        getEndpoint(fhirVersion, terminologyEndpoint),
                                        usePut == null ? Boolean.FALSE : usePut.booleanValue()))));
    }

    /**
     * Implements a $package operation following the <a href="https://build.fhir.org/ig/HL7/crmi-ig/branches/master/packaging.html">CRMI IG</a>.
     *
     * <p>Honors the FHIR Asynchronous Request Pattern: when the request carries
     * {@code Prefer: respond-async} the operation returns {@code 202 Accepted} with a
     * {@code Content-Location} header and runs in the background; otherwise it responds synchronously.
     *
     * @param id the id of the Resource.
     * @param canonical the canonical identifier for the Resource (optionally version-specific).
     * @param url canonical URL of the Resource when invoked at the resource type level. This is exclusive with the id and canonical parameters.
     * @param version version of the Resource when invoked at the resource type level. This is exclusive with the id and canonical parameters.
     * @param terminologyEndpoint the FHIR {@link Endpoint} Endpoint resource or url to use to access terminology (i.e. valuesets, codesystems, naming systems, concept maps, and membership testing) referenced by the Resource. If no terminology endpoint is supplied, the evaluation will attempt to use the server on which the operation is being performed as the terminology server.
     * @param usePut the boolean value to determine if the Bundle returned uses PUT or POST request methods.  Defaults to false.
     * @param requestDetails the details (such as tenant) of this request. Usually autopopulated by HAPI.
     * @return a Bundle containing the ValueSet and all related CodeSystem and ValueSet resources
     */
    @Operation(
            name = ProviderConstants.CR_OPERATION_PACKAGE,
            idempotent = true,
            type = ImplementationGuide.class,
            manualResponse = true)
    public void packageImplementationGuide(
            @OperationParam(name = "id") StringType id,
            @OperationParam(name = "canonical", typeName = "canonical") IPrimitiveType<String> canonical,
            @OperationParam(name = "url", typeName = "uri") IPrimitiveType<String> url,
            @OperationParam(name = "version") StringType version,
            @OperationParam(name = "terminologyEndpoint") Parameters.ParametersParameterComponent terminologyEndpoint,
            @OperationParam(name = "usePut") BooleanType usePut,
            RequestDetails requestDetails)
            throws InternalErrorException, FHIRException {
        asyncHelper.executeOrRespondAsync(
                requestDetails,
                rd -> execute(() -> implementationGuideProcessorFactory
                        .create(rd)
                        .packageImplementationGuide(
                                Eithers.for3(
                                        getCanonicalType(fhirVersion, canonical, url, version),
                                        getIdType(fhirVersion, "Library", id),
                                        null),
                                packageParameters(
                                        fhirVersion,
                                        getEndpoint(fhirVersion, terminologyEndpoint),
                                        usePut == null ? Boolean.FALSE : usePut.booleanValue()))));
    }
}
