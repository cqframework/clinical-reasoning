package org.opencds.cqf.fhir.cr.hapi.common;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.api.Constants;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import ca.uhn.fhir.rest.api.server.SystemRequestDetails;
import ca.uhn.fhir.rest.server.RestfulServerUtils;
import ca.uhn.fhir.rest.server.exceptions.InternalErrorException;
import ca.uhn.fhir.rest.server.servlet.ServletRequestDetails;
import ca.uhn.fhir.util.OperationOutcomeUtil;
import java.io.IOException;
import java.util.function.Function;
import org.hl7.fhir.instance.model.api.IBaseOperationOutcome;
import org.hl7.fhir.instance.model.api.IBaseResource;

/**
 * Bridges synchronous operation provider methods (e.g. {@code $package}, {@code $create-changelog})
 * to the <a href="https://hl7.org/fhir/async.html">FHIR Asynchronous Request Pattern</a>.
 *
 * <p>Provider methods that delegate here must be declared {@code @Operation(manualResponse = true)}
 * and return {@code void}: in that mode HAPI performs no serialization and sets no status code, so
 * this helper owns the entire HTTP response. The synchronous branch is written through HAPI's own
 * {@link RestfulServerUtils#streamResponseAsResource} which preserves the non-async behaviour.
 *
 * <p>When a request carries {@code Prefer: respond-async} (and async is enabled), the work is
 * detached from the live request and handed to this helper's {@link AsyncJobService}; the client
 * receives an immediate {@code 202 Accepted} with a {@code Content-Location} header pointing at that
 * service's status poll endpoint ({@link AsyncJobService#getStatusOperationName()}).
 */
public class AsyncOperationHelper {

    public static final String JOB_ID_PARAM = "_jobId";

    /** When {@code null}, async is disabled and every request is served synchronously. */
    private final AsyncJobService jobService;

    public AsyncOperationHelper(AsyncJobService jobService) {
        this.jobService = jobService;
    }

    /** A helper that always serves synchronously — used where async has not been wired in. */
    public static AsyncOperationHelper disabled() {
        return new AsyncOperationHelper(null);
    }

    public boolean isAsyncRequested(RequestDetails requestDetails) {
        if (jobService == null) {
            return false;
        }
        var prefer = requestDetails.getHeader(Constants.HEADER_PREFER);
        return prefer != null && prefer.toLowerCase().contains(Constants.HEADER_PREFER_RESPOND_ASYNC);
    }

    /**
     * Execute (or asynchronously schedule) an operation and write the response.
     *
     * @param requestDetails the live request
     * @param work performs the operation against the supplied {@link RequestDetails}. For a
     *     synchronous request this is the live request; for an async request it is a detached copy
     *     safe to use after the originating request has returned.
     */
    public void executeOrRespondAsync(
            RequestDetails requestDetails, Function<RequestDetails, ? extends IBaseResource> work) {
        if (isAsyncRequested(requestDetails)) {
            var detached = detach(requestDetails);
            var jobId = jobService.submit(() -> work.apply(detached));
            writeAccepted(requestDetails, jobId);
        } else {
            writeResource(
                    requestDetails,
                    jobService.getOperationName(),
                    work.apply(requestDetails),
                    Constants.STATUS_HTTP_200_OK);
        }
    }

    private void writeAccepted(RequestDetails requestDetails, String jobId) {
        requestDetails
                .getResponse()
                .addHeader(
                        Constants.HEADER_CONTENT_LOCATION,
                        buildPollUrl(requestDetails, jobService.getStatusOperationName(), jobId));
        var outcome = informationalOutcome(
                requestDetails.getFhirContext(),
                "Request accepted for asynchronous processing. Poll the Content-Location URL for the result.");
        writeResource(requestDetails, jobService.getOperationName(), outcome, Constants.STATUS_HTTP_202_ACCEPTED);
    }

    /** Build the absolute poll URL for a system-level status operation (e.g. {@code $package-status}). */
    static String buildPollUrl(RequestDetails requestDetails, String statusOperationName, String jobId) {
        var base = requestDetails.getFhirServerBase();
        var separator = base != null && base.endsWith("/") ? "" : "/";
        return base + separator + statusOperationName + "?" + JOB_ID_PARAM + "=" + jobId;
    }

    static IBaseOperationOutcome informationalOutcome(FhirContext ctx, String message) {
        var outcome = OperationOutcomeUtil.newInstance(ctx);
        OperationOutcomeUtil.addIssue(ctx, outcome, "information", message, null, "informational");
        return outcome;
    }

    /**
     * Stream a resource as the HTTP response using HAPI's standard serialization path, faithfully
     * reproducing what HAPI would otherwise have done for a returned resource (summary mode,
     * content negotiation, gzip), but with an explicit status code.
     */
    static void writeResource(
            RequestDetails requestDetails, String operationName, IBaseResource resource, int statusCode) {
        try {
            RestfulServerUtils.streamResponseAsResource(
                    requestDetails.getServer(),
                    resource,
                    RestfulServerUtils.determineSummaryMode(requestDetails),
                    statusCode,
                    false,
                    requestDetails.isRespondGzip(),
                    requestDetails);
        } catch (IOException e) {
            throw new InternalErrorException("Failed to write " + operationName + " response: " + e.getMessage(), e);
        }
    }

    /**
     * Produce a {@link RequestDetails} that is safe to use on a worker thread after the originating
     * request has completed, while preserving the caller's identity so authorization/consent
     * enforcement matches the synchronous path.
     *
     * <p>For an HTTP request this returns a {@link DetachedServletRequestDetails} — still a
     * {@link ServletRequestDetails}, so interceptors do not treat it as a trusted internal call the
     * way they would a {@link SystemRequestDetails}. Must be called on the request thread (the copy
     * reads the live request). Non-servlet (already-internal) callers are copied as a system request.
     */
    private static RequestDetails detach(RequestDetails requestDetails) {
        if (requestDetails instanceof ServletRequestDetails servletRequestDetails) {
            return new DetachedServletRequestDetails(servletRequestDetails);
        }
        var detached = new SystemRequestDetails(requestDetails);
        if (detached.getFhirContext() == null) {
            detached.setFhirContext(requestDetails.getFhirContext());
        }
        return detached;
    }
}
