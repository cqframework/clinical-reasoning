package org.opencds.cqf.fhir.cr.hapi.common;

import static org.opencds.cqf.fhir.utility.Constants.CRMI_OPERATION_RELEASE;

import ca.uhn.fhir.rest.annotation.Operation;
import ca.uhn.fhir.rest.annotation.OperationParam;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import org.hl7.fhir.instance.model.api.IPrimitiveType;

/**
 * System-level poll endpoint for asynchronous {@code $release} jobs:
 * {@code GET [base]/$release-status?_jobId={id}}. See {@link BaseAsyncJobStatusProvider}.
 */
public class ReleaseAsyncJobStatusProvider extends BaseAsyncJobStatusProvider {

    public static final String OPERATION_NAME = CRMI_OPERATION_RELEASE + AsyncJobService.STATUS_OPERATION_SUFFIX;

    /**
     * @param jobService the {@code $release} job service.
     */
    public ReleaseAsyncJobStatusProvider(AsyncJobService jobService) {
        super(jobService);
    }

    @Operation(name = OPERATION_NAME, idempotent = true, manualResponse = true, global = true)
    public void releaseStatus(
            @OperationParam(name = AsyncOperationHelper.JOB_ID_PARAM, typeName = "string") IPrimitiveType<String> jobId,
            RequestDetails requestDetails) {
        writeStatus(jobId, requestDetails);
    }
}
