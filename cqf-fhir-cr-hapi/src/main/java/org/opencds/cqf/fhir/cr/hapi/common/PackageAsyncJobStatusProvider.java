package org.opencds.cqf.fhir.cr.hapi.common;

import ca.uhn.fhir.rest.annotation.Operation;
import ca.uhn.fhir.rest.annotation.OperationParam;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import ca.uhn.fhir.rest.server.provider.ProviderConstants;
import org.hl7.fhir.instance.model.api.IPrimitiveType;

/**
 * System-level poll endpoint for asynchronous {@code $package} jobs:
 * {@code GET [base]/$package-status?_jobId={id}}. See {@link BaseAsyncJobStatusProvider}.
 */
public class PackageAsyncJobStatusProvider extends BaseAsyncJobStatusProvider {

    public static final String OPERATION_NAME =
            ProviderConstants.CR_OPERATION_PACKAGE + AsyncJobService.STATUS_OPERATION_SUFFIX;

    /**
     * @param jobService the {@code $package} job service.
     */
    public PackageAsyncJobStatusProvider(AsyncJobService jobService) {
        super(jobService);
    }

    @Operation(name = OPERATION_NAME, idempotent = true, manualResponse = true, global = true)
    public void packageStatus(
            @OperationParam(name = AsyncOperationHelper.JOB_ID_PARAM, typeName = "string") IPrimitiveType<String> jobId,
            RequestDetails requestDetails) {
        writeStatus(jobId, requestDetails);
    }
}
