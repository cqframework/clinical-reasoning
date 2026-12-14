package org.opencds.cqf.fhir.cr.hapi.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.api.Constants;
import ca.uhn.fhir.rest.api.server.IRestfulResponse;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import ca.uhn.fhir.rest.server.IRestfulServerDefaults;
import ca.uhn.fhir.rest.server.RestfulServerUtils;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import java.time.Instant;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.Binary;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.hl7.fhir.r4.model.StringType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

class BaseAsyncJobStatusProviderTest {

    private static final FhirContext CTX = FhirContext.forR4Cached();
    private static final StringType JOB_ID = new StringType("job-1");

    private AsyncJobService jobService;
    private CreateChangelogAsyncJobStatusProvider provider;
    private RequestDetails requestDetails;
    private IRestfulResponse response;

    @BeforeEach
    void setUp() {
        jobService = mock(AsyncJobService.class);
        when(jobService.getOperationName()).thenReturn("$create-changelog");
        when(jobService.getStatusOperationName()).thenReturn("$create-changelog-status");
        provider = new CreateChangelogAsyncJobStatusProvider(jobService);

        requestDetails = mock(RequestDetails.class);
        response = mock(IRestfulResponse.class);
        when(requestDetails.getFhirContext()).thenReturn(CTX);
        when(requestDetails.getFhirServerBase()).thenReturn("http://host/fhir");
        when(requestDetails.getResponse()).thenReturn(response);
        when(requestDetails.getServer()).thenReturn(mock(IRestfulServerDefaults.class));
    }

    private static void verifyWritten(MockedStatic<RestfulServerUtils> util, IBaseResource resource, int status) {
        util.verify(() -> RestfulServerUtils.streamResponseAsResource(
                any(IRestfulServerDefaults.class), eq(resource), any(), eq(status), eq(false), anyBoolean(), any()));
    }

    @Test
    void completedJob_writesResultWith200() {
        var job = new AsyncJob("job-1", Instant.now());
        var binary = new Binary();
        job.markCompleted(binary, Instant.now());
        when(jobService.get("job-1")).thenReturn(job);

        try (MockedStatic<RestfulServerUtils> util = Mockito.mockStatic(RestfulServerUtils.class)) {
            provider.createChangelogStatus(JOB_ID, requestDetails);
            verifyWritten(util, binary, Constants.STATUS_HTTP_200_OK);
        }
    }

    @Test
    void runningJob_writes202_withContentLocationForItsOwnStatusOperation() {
        var job = new AsyncJob("job-1", Instant.now());
        job.markInProgress();
        when(jobService.get("job-1")).thenReturn(job);

        try (MockedStatic<RestfulServerUtils> util = Mockito.mockStatic(RestfulServerUtils.class)) {
            provider.createChangelogStatus(JOB_ID, requestDetails);
            util.verify(() -> RestfulServerUtils.streamResponseAsResource(
                    any(IRestfulServerDefaults.class),
                    any(IBaseResource.class),
                    any(),
                    eq(Constants.STATUS_HTTP_202_ACCEPTED),
                    eq(false),
                    anyBoolean(),
                    any()));
        }
        verify(response)
                .addHeader(Constants.HEADER_CONTENT_LOCATION, "http://host/fhir/$create-changelog-status?_jobId=job-1");
    }

    @Test
    void failedJob_writesOperationOutcomeWithTheJobsStatusCode() {
        var job = new AsyncJob("job-1", Instant.now());
        job.markFailed("Library/missing not found", 404, Instant.now());
        when(jobService.get("job-1")).thenReturn(job);

        var captor = ArgumentCaptor.forClass(IBaseResource.class);
        try (MockedStatic<RestfulServerUtils> util = Mockito.mockStatic(RestfulServerUtils.class)) {
            provider.createChangelogStatus(JOB_ID, requestDetails);
            util.verify(() -> RestfulServerUtils.streamResponseAsResource(
                    any(IRestfulServerDefaults.class),
                    captor.capture(),
                    any(),
                    eq(Constants.STATUS_HTTP_404_NOT_FOUND),
                    eq(false),
                    anyBoolean(),
                    any()));
        }
        var outcome = (OperationOutcome) captor.getValue();
        assertEquals(
                OperationOutcome.IssueSeverity.ERROR, outcome.getIssueFirstRep().getSeverity());
        assertEquals("Library/missing not found", outcome.getIssueFirstRep().getDiagnostics());
    }

    @Test
    void failedJobWithoutStatusCode_fallsBackTo500() {
        var job = mock(AsyncJob.class);
        when(job.snapshot()).thenReturn(new AsyncJob.Snapshot(AsyncJob.Status.FAILED, null, null, null, Instant.now()));
        when(jobService.get("job-1")).thenReturn(job);

        try (MockedStatic<RestfulServerUtils> util = Mockito.mockStatic(RestfulServerUtils.class)) {
            provider.createChangelogStatus(JOB_ID, requestDetails);
            util.verify(() -> RestfulServerUtils.streamResponseAsResource(
                    any(IRestfulServerDefaults.class),
                    any(IBaseResource.class),
                    any(),
                    eq(Constants.STATUS_HTTP_500_INTERNAL_ERROR),
                    eq(false),
                    anyBoolean(),
                    any()));
        }
    }

    @Test
    void unknownJob_throwsNotFoundNamingTheOperation() {
        var unknownJobId = new StringType("not-found");
        var ex = assertThrows(
                ResourceNotFoundException.class, () -> provider.createChangelogStatus(unknownJobId, requestDetails));
        assertTrue(ex.getMessage().contains("$create-changelog"), ex.getMessage());
    }

    @Test
    void missingJobId_throwsInvalidRequest() {
        assertThrows(InvalidRequestException.class, () -> provider.createChangelogStatus(null, requestDetails));
        var missingJobId = new StringType(" ");
        assertThrows(InvalidRequestException.class, () -> provider.createChangelogStatus(missingJobId, requestDetails));
        var nullValuedJobId = new StringType();
        assertThrows(
                InvalidRequestException.class, () -> provider.createChangelogStatus(nullValuedJobId, requestDetails));
    }

    @Test
    void packageStatusProvider_servesThePackageStatusOperation() {
        when(jobService.getOperationName()).thenReturn("$package");
        var job = new AsyncJob("job-1", Instant.now());
        var bundle = new Bundle();
        job.markCompleted(bundle, Instant.now());
        when(jobService.get("job-1")).thenReturn(job);

        assertEquals("$package-status", PackageAsyncJobStatusProvider.OPERATION_NAME);
        try (MockedStatic<RestfulServerUtils> util = Mockito.mockStatic(RestfulServerUtils.class)) {
            new PackageAsyncJobStatusProvider(jobService).packageStatus(JOB_ID, requestDetails);
            verifyWritten(util, bundle, Constants.STATUS_HTTP_200_OK);
        }
    }

    @Test
    void releaseStatusProvider_servesTheReleaseStatusOperation() {
        when(jobService.getOperationName()).thenReturn("$release");
        var job = new AsyncJob("job-1", Instant.now());
        var bundle = new Bundle();
        job.markCompleted(bundle, Instant.now());
        when(jobService.get("job-1")).thenReturn(job);

        assertEquals("$release-status", ReleaseAsyncJobStatusProvider.OPERATION_NAME);
        try (MockedStatic<RestfulServerUtils> util = Mockito.mockStatic(RestfulServerUtils.class)) {
            new ReleaseAsyncJobStatusProvider(jobService).releaseStatus(JOB_ID, requestDetails);
            verifyWritten(util, bundle, Constants.STATUS_HTTP_200_OK);
        }
    }
}
