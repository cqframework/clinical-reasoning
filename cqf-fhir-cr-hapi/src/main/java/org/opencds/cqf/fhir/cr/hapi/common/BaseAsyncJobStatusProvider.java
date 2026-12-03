package org.opencds.cqf.fhir.cr.hapi.common;

import ca.uhn.fhir.rest.api.Constants;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import ca.uhn.fhir.util.OperationOutcomeUtil;
import org.hl7.fhir.instance.model.api.IPrimitiveType;

/**
 * Shared implementation of a system-level poll endpoint for asynchronous jobs, implementing the
 * status side of the <a href="https://hl7.org/fhir/async.html">FHIR Asynchronous Request Pattern</a>.
 *
 * <p>HAPI binds operations from compile-time {@code @Operation} annotations, so each async operation
 * has a small subclass declaring its own {@code <operation>-status} endpoint that delegates to
 * {@link #writeStatus}.
 *
 * <p>Invoked as {@code GET [base]/<operation>-status?_jobId={id}}. While the job is running it returns
 * {@code 202 Accepted} (echoing the {@code Content-Location}); on success it returns {@code 200} with
 * the operation's result; on failure it returns the status code the synchronous call would have
 * produced (falling back to {@code 500}) with an OperationOutcome.
 *
 * <p>Subclass methods must be {@code manualResponse = true} so this class owns the HTTP status code.
 */
public abstract class BaseAsyncJobStatusProvider {

    private final AsyncJobService jobService;

    protected BaseAsyncJobStatusProvider(AsyncJobService jobService) {
        this.jobService = jobService;
    }

    protected void writeStatus(IPrimitiveType<String> jobId, RequestDetails requestDetails) {
        if (jobId == null
                || jobId.getValueAsString() == null
                || jobId.getValueAsString().isBlank()) {
            throw new InvalidRequestException(
                    "The '%s' parameter is required.".formatted(AsyncOperationHelper.JOB_ID_PARAM));
        }

        var job = jobService.get(jobId.getValueAsString());
        if (job == null) {
            throw new ResourceNotFoundException(
                    "No %s job found with id: %s".formatted(jobService.getOperationName(), jobId.getValueAsString()));
        }

        // Read a single consistent snapshot so status/result/error can't shift between checks.
        var snapshot = job.snapshot();
        switch (snapshot.status()) {
            case COMPLETED ->
                AsyncOperationHelper.writeResource(
                        requestDetails, jobService.getOperationName(), snapshot.result(), Constants.STATUS_HTTP_200_OK);
            case FAILED -> writeFailure(requestDetails, snapshot);
            default -> writeInProgress(requestDetails, job.getId());
        }
    }

    private void writeInProgress(RequestDetails requestDetails, String jobId) {
        requestDetails
                .getResponse()
                .addHeader(
                        Constants.HEADER_CONTENT_LOCATION,
                        AsyncOperationHelper.buildPollUrl(requestDetails, jobService.getStatusOperationName(), jobId));
        var outcome = AsyncOperationHelper.informationalOutcome(
                requestDetails.getFhirContext(),
                "The %s job is still processing.".formatted(jobService.getOperationName()));
        AsyncOperationHelper.writeResource(
                requestDetails, jobService.getOperationName(), outcome, Constants.STATUS_HTTP_202_ACCEPTED);
    }

    private void writeFailure(RequestDetails requestDetails, AsyncJob.Snapshot snapshot) {
        var ctx = requestDetails.getFhirContext();
        var outcome = OperationOutcomeUtil.newInstance(ctx);
        var message = snapshot.error() == null
                ? "The %s job failed.".formatted(jobService.getOperationName())
                : snapshot.error();
        OperationOutcomeUtil.addIssue(ctx, outcome, "error", message, null, "exception");
        var statusCode = snapshot.errorStatusCode() == null
                ? Constants.STATUS_HTTP_500_INTERNAL_ERROR
                : snapshot.errorStatusCode();
        AsyncOperationHelper.writeResource(requestDetails, jobService.getOperationName(), outcome, statusCode);
    }
}
