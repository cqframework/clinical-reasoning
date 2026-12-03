package org.opencds.cqf.fhir.cr.hapi.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import ca.uhn.fhir.rest.server.exceptions.UnprocessableEntityException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.hl7.fhir.instance.model.api.IBaseBundle;
import org.hl7.fhir.r4.model.Bundle;
import org.junit.jupiter.api.Test;

class AsyncJobServiceTest {

    private static final String OPERATION = "$package";
    private static final long TIMEOUT_MS = 5_000;
    private static final long POLL_MS = 20;

    /** Poll until the job finishes; fail if it does not complete within the timeout. */
    @SuppressWarnings({"BusyWait", "java:S2925"})
    private static void awaitDone(AsyncJobService service, String jobId) {
        var deadline = System.currentTimeMillis() + TIMEOUT_MS;
        while (System.currentTimeMillis() < deadline) {
            var job = service.get(jobId);
            if (job != null && job.isDone()) {
                return;
            }
            try {
                Thread.sleep(POLL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for job " + jobId);
            }
        }
        fail("job " + jobId + " did not finish within " + TIMEOUT_MS + "ms");
    }

    @Test
    void submitAndComplete_reachesCompletedWithSuppliedBundle() {
        var service = new AsyncJobService(OPERATION, 1, Duration.ofMinutes(1));
        try {
            var bundle = new Bundle();
            Supplier<IBaseBundle> work = () -> bundle;

            var id = service.submit(work);
            assertNotNull(id);

            var job = service.get(id);
            assertNotNull(job);

            awaitDone(service, id);

            var snapshot = service.get(id).snapshot();
            assertEquals(AsyncJob.Status.COMPLETED, snapshot.status());
            assertSame(bundle, snapshot.result());
            assertNull(snapshot.error());
            assertNotNull(snapshot.finishedAt());
        } finally {
            service.shutdown();
        }
    }

    @Test
    void workThatThrowsWithMessage_endsFailedWithThatMessage() {
        var service = new AsyncJobService(OPERATION, 1, Duration.ofMinutes(1));
        try {
            Supplier<IBaseBundle> work = () -> {
                throw new RuntimeException("problem");
            };

            var id = service.submit(work);
            awaitDone(service, id);

            var snapshot = service.get(id).snapshot();
            assertEquals(AsyncJob.Status.FAILED, snapshot.status());
            assertEquals("problem", snapshot.error());
            assertEquals(500, snapshot.errorStatusCode(), "unexpected exceptions should map to 500");
            assertNull(snapshot.result());
        } finally {
            service.shutdown();
        }
    }

    @Test
    void workThatThrowsWithNullMessage_endsFailedWithSimpleClassName() {
        var service = new AsyncJobService(OPERATION, 1, Duration.ofMinutes(1));
        try {
            Supplier<IBaseBundle> work = () -> {
                throw new RuntimeException();
            };

            var id = service.submit(work);
            awaitDone(service, id);

            var snapshot = service.get(id).snapshot();
            assertEquals(AsyncJob.Status.FAILED, snapshot.status());
            assertEquals("RuntimeException", snapshot.error());
        } finally {
            service.shutdown();
        }
    }

    @Test
    void getUnknownId_returnsNull() {
        var service = new AsyncJobService(OPERATION, 1, Duration.ofMinutes(1));
        try {
            assertNull(service.get("no-such-job"));
        } finally {
            service.shutdown();
        }
    }

    @Test
    void defaultConstructor_canSubmitAndComplete() {
        var service = new AsyncJobService(OPERATION);
        try {
            var bundle = new Bundle();
            var id = service.submit(() -> bundle);
            awaitDone(service, id);

            var snapshot = service.get(id).snapshot();
            assertEquals(AsyncJob.Status.COMPLETED, snapshot.status());
            assertSame(bundle, snapshot.result());
        } finally {
            service.shutdown();
        }
    }

    @Test
    @SuppressWarnings("java:S2925")
    void submit_purgesExpiredFinishedJobs() throws Exception {
        var service = new AsyncJobService(OPERATION, 1, Duration.ofMillis(1));
        try {
            var firstId = service.submit(Bundle::new);
            awaitDone(service, firstId);
            assertNotNull(service.get(firstId));

            // Let the first job age past the (very short) retention window.
            Thread.sleep(20);

            // submit() triggers purgeExpired(), which should evict the aged, finished first job.
            var secondId = service.submit(Bundle::new);

            assertNull(service.get(firstId), "expired finished job should have been purged");
            assertNotNull(service.get(secondId), "freshly submitted job should be present");

            awaitDone(service, secondId);
        } finally {
            service.shutdown();
        }
    }

    @Test
    @SuppressWarnings("ResultOfMethodCallIgnored")
    void purge_keepsRunningAndRecentlyFinishedJobs() throws Exception {
        // Long retention so a finished job stays "recent" (isBefore(cutoff) == false).
        var service = new AsyncJobService(OPERATION, 1, Duration.ofHours(1));
        var release = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        try {
            // A finished-but-recent job.
            var finishedId = service.submit(Bundle::new);
            awaitDone(service, finishedId);

            // A job that blocks the single worker, so it stays IN_PROGRESS (isDone() == false).
            var runningId = service.submit(() -> {
                started.countDown();
                try {
                    release.await(TIMEOUT_MS, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return new Bundle();
            });
            assertTrue(started.await(TIMEOUT_MS, TimeUnit.MILLISECONDS), "blocking job should start");

            // submit() triggers purgeExpired() while one job is finished-but-recent and another is
            // still running; neither is eligible for eviction.
            var thirdId = service.submit(Bundle::new);

            assertNotNull(service.get(finishedId), "recently finished job should be kept");
            assertNotNull(service.get(runningId), "in-progress job should be kept");
            assertNotNull(service.get(thirdId));
        } finally {
            release.countDown();
            service.shutdown();
        }
    }

    @Test
    void shutdown_isSafeToCallTwice() {
        var service = new AsyncJobService(OPERATION, 1, Duration.ofMinutes(1));
        service.shutdown();
        // A second shutdown() must not throw.
        service.shutdown();
        assertTrue(true);
    }

    @Test
    void workThatThrowsServerResponseException_preservesItsStatusCode() {
        var service = new AsyncJobService(OPERATION, 1, Duration.ofMinutes(1));
        try {
            var notFound = service.submit(() -> {
                throw new ResourceNotFoundException("missing");
            });
            var unprocessable = service.submit(() -> {
                throw new UnprocessableEntityException("bad");
            });
            awaitDone(service, notFound);
            awaitDone(service, unprocessable);

            var notFoundSnapshot = service.get(notFound).snapshot();
            assertEquals(AsyncJob.Status.FAILED, notFoundSnapshot.status());
            assertEquals(404, notFoundSnapshot.errorStatusCode());
            assertTrue(notFoundSnapshot.error().contains("missing"));

            var unprocessableSnapshot = service.get(unprocessable).snapshot();
            assertEquals(AsyncJob.Status.FAILED, unprocessableSnapshot.status());
            assertEquals(422, unprocessableSnapshot.errorStatusCode());
            assertTrue(unprocessableSnapshot.error().contains("bad"));
        } finally {
            service.shutdown();
        }
    }

    @Test
    void statusOperationName_isOperationNameSuffixedWithStatus() {
        var packageService = new AsyncJobService("$package", 1, Duration.ofMinutes(1));
        var changelogService = new AsyncJobService("$create-changelog", 1, Duration.ofMinutes(1));
        try {
            assertEquals("$package", packageService.getOperationName());
            assertEquals("$package-status", packageService.getStatusOperationName());
            assertEquals(PackageAsyncJobStatusProvider.OPERATION_NAME, packageService.getStatusOperationName());
            assertEquals("$create-changelog", changelogService.getOperationName());
            assertEquals("$create-changelog-status", changelogService.getStatusOperationName());
            assertEquals(
                    CreateChangelogAsyncJobStatusProvider.OPERATION_NAME, changelogService.getStatusOperationName());
        } finally {
            packageService.shutdown();
            changelogService.shutdown();
        }
    }

    @Test
    void jobsRunOnAWorkerThreadNamedForTheOperation() throws Exception {
        var service = new AsyncJobService("$create-changelog", 1, Duration.ofMinutes(1));
        var threadName = new AtomicReference<String>();
        try {
            var id = service.submit(() -> {
                threadName.set(Thread.currentThread().getName());
                return new Bundle();
            });
            awaitDone(service, id);
            assertEquals("create-changelog-async-worker", threadName.get());
        } finally {
            service.shutdown();
        }
    }
}
