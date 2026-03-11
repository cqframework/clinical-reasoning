package org.opencds.cqf.fhir.cr.hapi.r4.implementationguide;

import static org.opencds.cqf.fhir.cr.hapi.common.CrExceptionTranslator.execute;
import static org.opencds.cqf.fhir.cr.hapi.common.IdHelper.getIdType;
import static org.opencds.cqf.fhir.cr.hapi.common.ParameterHelper.getStringValue;
import static org.opencds.cqf.fhir.utility.Constants.CRMI_OPERATION_RELEASE;
import static org.opencds.cqf.fhir.utility.EndpointHelper.getEndpoint;

import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.model.api.annotation.Description;
import ca.uhn.fhir.rest.annotation.IdParam;
import ca.uhn.fhir.rest.annotation.Operation;
import ca.uhn.fhir.rest.annotation.OperationParam;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.r4.model.BooleanType;
import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.Endpoint;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.ImplementationGuide;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.Parameters.ParametersParameterComponent;
import org.hl7.fhir.r4.model.StringType;
import org.opencds.cqf.fhir.cr.hapi.common.AsyncOperationHelper;
import org.opencds.cqf.fhir.cr.hapi.common.IImplementationGuideProcessorFactory;
import org.opencds.cqf.fhir.utility.monad.Eithers;

public class ImplementationGuideReleaseProvider {
    private final IImplementationGuideProcessorFactory implementationGuideProcessorFactory;
    private final AsyncOperationHelper asyncHelper;
    private final FhirVersionEnum fhirVersion;

    public ImplementationGuideReleaseProvider(
            IImplementationGuideProcessorFactory implementationGuideProcessorFactory) {
        this(implementationGuideProcessorFactory, AsyncOperationHelper.disabled());
    }

    public ImplementationGuideReleaseProvider(
            IImplementationGuideProcessorFactory implementationGuideProcessorFactory,
            AsyncOperationHelper asyncHelper) {
        this.implementationGuideProcessorFactory = implementationGuideProcessorFactory;
        this.asyncHelper = asyncHelper;
        fhirVersion = FhirVersionEnum.R4;
    }

    /**
     * Sets the status of an existing artifact to Active if it has status Draft. The response is a
     * transaction-response Bundle of the updated resources.
     *
     * <p>Honors the FHIR Asynchronous Request Pattern: when the request carries
     * {@code Prefer: respond-async} the operation returns {@code 202 Accepted} with a
     * {@code Content-Location} header pointing at {@code $release-status} and runs in the
     * background; otherwise it responds synchronously.
     *
     * @param id                 the {@link IdType IdType}, always an argument for instance level operations
     * @param version            new version in the form MAJOR.MINOR.PATCH
     * @param versionBehavior    how to handle differences between the user-provided and incumbent versions
     * @param latestFromTxServer whether to query the TxServer if version information is missing from references
     * @param requestDetails     the {@link RequestDetails RequestDetails}
     */
    @Operation(
            name = CRMI_OPERATION_RELEASE,
            idempotent = true,
            global = true,
            type = ImplementationGuide.class,
            manualResponse = true)
    @Description(shortDefinition = CRMI_OPERATION_RELEASE, value = "Release an existing draft artifact")
    @SuppressWarnings("java:S107")
    public void releaseImplementationGuide(
            @IdParam IdType id,
            @OperationParam(name = "version") StringType version,
            @OperationParam(name = "versionBehavior") CodeType versionBehavior,
            @OperationParam(name = "latestFromTxServer") BooleanType latestFromTxServer,
            @OperationParam(name = "requireNonExperimental") CodeType requireNonExperimental,
            @OperationParam(name = "terminologyEndpoint") ParametersParameterComponent terminologyEndpoint,
            @OperationParam(name = "releaseLabel") StringType releaseLabel,
            RequestDetails requestDetails)
            throws FHIRException {
        release(
                id,
                version,
                versionBehavior,
                latestFromTxServer,
                requireNonExperimental,
                terminologyEndpoint,
                releaseLabel,
                requestDetails);
    }

    @Operation(
            name = CRMI_OPERATION_RELEASE,
            idempotent = true,
            global = true,
            type = ImplementationGuide.class,
            manualResponse = true)
    @Description(shortDefinition = CRMI_OPERATION_RELEASE, value = "Release an existing draft artifact")
    @SuppressWarnings("java:S107")
    public void releaseImplementationGuide(
            @OperationParam(name = "id") StringType id,
            @OperationParam(name = "version") StringType version,
            @OperationParam(name = "versionBehavior") CodeType versionBehavior,
            @OperationParam(name = "latestFromTxServer") BooleanType latestFromTxServer,
            @OperationParam(name = "requireNonExperimental") CodeType requireNonExperimental,
            @OperationParam(name = "terminologyEndpoint") ParametersParameterComponent terminologyEndpoint,
            @OperationParam(name = "releaseLabel") StringType releaseLabel,
            RequestDetails requestDetails)
            throws FHIRException {
        release(
                getIdType(fhirVersion, "ImplementationGuide", id),
                version,
                versionBehavior,
                latestFromTxServer,
                requireNonExperimental,
                terminologyEndpoint,
                releaseLabel,
                requestDetails);
    }

    @SuppressWarnings("java:S107")
    private void release(
            IIdType id,
            StringType version,
            CodeType versionBehavior,
            BooleanType latestFromTxServer,
            CodeType requireNonExperimental,
            ParametersParameterComponent terminologyEndpoint,
            StringType releaseLabel,
            RequestDetails requestDetails) {
        var params = getReleaseParameters(
                getStringValue(version),
                versionBehavior,
                latestFromTxServer,
                requireNonExperimental,
                getEndpoint(fhirVersion, terminologyEndpoint),
                getStringValue(releaseLabel));
        asyncHelper.executeOrRespondAsync(
                requestDetails,
                rd -> execute(() -> implementationGuideProcessorFactory
                        .create(rd)
                        .releaseImplementationGuide(Eithers.forMiddle3(id), params)));
    }

    private static Parameters getReleaseParameters(
            String version,
            CodeType versionBehavior,
            BooleanType latestFromTxServer,
            CodeType requireNonExperimental,
            IBaseResource terminologyEndpoint,
            String releaseLabel) {
        var params = new Parameters();
        if (version != null) {
            params.addParameter("version", version);
        }
        if (versionBehavior != null) {
            params.addParameter("versionBehavior", versionBehavior);
        }
        if (latestFromTxServer != null && latestFromTxServer.hasValue()) {
            params.addParameter("latestFromTxServer", latestFromTxServer.getValue());
        }
        if (requireNonExperimental != null) {
            params.addParameter("requireNonExperimental", requireNonExperimental);
        }
        if (releaseLabel != null) {
            params.addParameter("releaseLabel", releaseLabel);
        }
        if (terminologyEndpoint != null) {
            params.addParameter().setName("terminologyEndpoint").setResource((Endpoint) terminologyEndpoint);
        }
        return params;
    }
}
