package org.opencds.cqf.fhir.cr.hapi.common;

import ca.uhn.fhir.rest.annotation.Operation;
import ca.uhn.fhir.rest.annotation.OperationParam;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import org.hl7.fhir.instance.model.api.IPrimitiveType;

/**
 * System-level poll endpoint for asynchronous {@code $create-changelog} jobs:
 * {@code GET [base]/$create-changelog-status?_jobId={id}}. See {@link BaseAsyncJobStatusProvider}.
 */
public class CreateChangelogAsyncJobStatusProvider extends BaseAsyncJobStatusProvider {

    public static final String CREATE_CHANGELOG_OPERATION = "$create-changelog";
    public static final String OPERATION_NAME = CREATE_CHANGELOG_OPERATION + AsyncJobService.STATUS_OPERATION_SUFFIX;

    /**
     * @param jobService the {@code $create-changelog} job service.
     */
    public CreateChangelogAsyncJobStatusProvider(AsyncJobService jobService) {
        super(jobService);
    }

    @Operation(name = OPERATION_NAME, idempotent = true, manualResponse = true, global = true)
    public void createChangelogStatus(
            @OperationParam(name = AsyncOperationHelper.JOB_ID_PARAM, typeName = "string") IPrimitiveType<String> jobId,
            RequestDetails requestDetails) {
        writeStatus(jobId, requestDetails);
    }
}
