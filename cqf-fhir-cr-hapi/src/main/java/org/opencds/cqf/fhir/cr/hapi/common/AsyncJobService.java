package org.opencds.cqf.fhir.cr.hapi.common;

import ca.uhn.fhir.rest.api.Constants;
import ca.uhn.fhir.rest.server.exceptions.BaseServerResponseException;
import jakarta.annotation.PreDestroy;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * In-memory registry and executor for asynchronous jobs.
 *
 * <p>This implements the server side of the
 * <a href="https://hl7.org/fhir/async.html">FHIR Asynchronous Request Pattern</a>: work is submitted
 * here, executed on a bounded worker pool, and the resulting resource (or error) is retained for later
 * retrieval by the operation's status poll endpoint.
 *
 * <p>Each operation gets its own instance — and therefore its own worker pool and job registry — so a
 * set of heavy jobs for one operation cannot block another.
 *
 * <p>The poll endpoint for an operation is {@link #getStatusOperationName()},
 * which by convention is the operation name suffixed with {@code -status}.
 *
 * <p>State is held in a {@link ConcurrentHashMap} and is therefore process-local.
 */
public class AsyncJobService {

    private static final Logger ourLog = LoggerFactory.getLogger(AsyncJobService.class);

    public static final String STATUS_OPERATION_SUFFIX = "-status";

    private static final int DEFAULT_THREAD_COUNT = 10;
    private static final Duration DEFAULT_RETENTION = Duration.ofHours(1);
    private static final Duration SHUTDOWN_GRACE = Duration.ofSeconds(30);

    private final String operationName;
    private final ConcurrentHashMap<String, AsyncJob> jobs = new ConcurrentHashMap<>();
    private final ExecutorService executor;
    private final Duration retention;

    /**
     * @param operationName the operation whose jobs this service runs, including the leading
     *     {@code $} (e.g. {@code $package})
     */
    public AsyncJobService(String operationName) {
        this(operationName, DEFAULT_THREAD_COUNT, DEFAULT_RETENTION);
    }

    public AsyncJobService(String operationName, int threadCount, Duration retention) {
        this.operationName = operationName;
        this.retention = retention;
        var threadName = operationName.replaceFirst("^\\$", "") + "-async-worker";
        this.executor = Executors.newFixedThreadPool(threadCount, runnable -> {
            var thread = new Thread(runnable, threadName);
            // Daemon threads so a forgotten job never blocks JVM shutdown. Lifecycle cleanup is
            // driven by {@link #shutdown()} (invoked by Spring via @PreDestroy on context close),
            // rather than a JVM shutdown hook — a hook would pin this instance for the life of the
            // JVM and would not run on context close/redeploy, leaking the pool.
            thread.setDaemon(true);
            return thread;
        });
    }

    /** The operation whose jobs this service runs. */
    public String getOperationName() {
        return operationName;
    }

    /** The system-level operation clients poll for this service's jobs. */
    public String getStatusOperationName() {
        return operationName + STATUS_OPERATION_SUFFIX;
    }

    /**
     * Submit work for asynchronous execution.
     *
     * @param work produces the operation's result resource; must be self-contained (it runs on a
     *     worker thread after the originating request has returned, so it must not reference the live
     *     request or response objects)
     * @return the generated job id, used to build the poll URL
     */
    public String submit(Supplier<? extends IBaseResource> work) {
        purgeExpired();
        var id = UUID.randomUUID().toString();
        var job = new AsyncJob(id, Instant.now());
        jobs.put(id, job);
        executor.submit(() -> run(job, work));
        return id;
    }

    public AsyncJob get(String jobId) {
        return jobs.get(jobId);
    }

    private void run(AsyncJob job, Supplier<? extends IBaseResource> work) {
        job.markInProgress();
        try {
            job.markCompleted(work.get(), Instant.now());
        } catch (Exception e) {
            ourLog.error("Asynchronous {} job {} failed", operationName, job.getId(), e);
            var message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            // Preserve the status the synchronous call would have returned, so an
            // async client sees the same failure semantics; anything unexpected is a 500.
            var statusCode = e instanceof BaseServerResponseException serverException
                    ? serverException.getStatusCode()
                    : Constants.STATUS_HTTP_500_INTERNAL_ERROR;
            job.markFailed(message, statusCode, Instant.now());
        }
    }

    /** Drop finished jobs whose results have outlived the retention window. */
    private void purgeExpired() {
        var cutoff = Instant.now().minus(retention);
        jobs.values().removeIf(job -> {
            var finishedAt = job.snapshot().finishedAt();
            return job.isDone() && finishedAt != null && finishedAt.isBefore(cutoff);
        });
    }

    /**
     * Shut down the worker pool. Invoked by Spring on context close via {@link PreDestroy}.
     */
    @PreDestroy
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(SHUTDOWN_GRACE.toSeconds(), TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
