package org.opencds.cqf.fhir.cr.hapi.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.interceptor.api.IInterceptorService;
import ca.uhn.fhir.rest.api.Constants;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.TreeSet;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.util.EntityUtils;
import org.hl7.fhir.r4.model.Binary;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.StringType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.opencds.cqf.fhir.cr.hapi.common.AsyncOperationHelper;
import org.opencds.cqf.fhir.cr.hapi.common.CreateChangelogAsyncJobStatusProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringExtension;

/**
 * Verifies the FHIR Asynchronous Request Pattern for {@code $create-changelog}. Uses the raw HTTP
 * client (rather than the FHIR {@code IGenericClient}) so HTTP status codes and headers are
 * observable.
 */
@ExtendWith(SpringExtension.class)
class CreateChangelogAsyncProviderIT extends BaseCrR4TestServer {

    private static final ContentType FHIR_JSON = ContentType.create("application/fhir+json", StandardCharsets.UTF_8);
    private static final String SOURCE_ID = "Library/SpecificationLibrary";
    private static final String SPECIFICATION_LIBRARY_URL =
            "http://ersd.aimsplatform.org/fhir/Library/SpecificationLibrary";

    @Autowired
    IInterceptorService interceptorService;

    private final PackageAsyncProviderIT.DenyNonSystemReads denyInterceptor =
            new PackageAsyncProviderIT.DenyNonSystemReads();

    @AfterEach
    void removeDenyInterceptor() {
        interceptorService.unregisterInterceptor(denyInterceptor);
    }

    /** Loads the source and target fixtures and returns the server-assigned id of the target Library. */
    private String loadFixturesAndGetTargetId() {
        loadBundle("small-diff-bundle.json");
        loadBundle("small-dxtc-modified-diff-bundle.json");
        var found = ourClient
                .search()
                .forResource(Library.class)
                .where(Library.URL.matches().value(SPECIFICATION_LIBRARY_URL))
                .and(Library.VERSION.exactly().code("1.0.0-draft"))
                .returnBundle(Bundle.class)
                .execute();
        assertEquals(1, found.getEntry().size(), "expected exactly one draft target Library");
        return "Library/"
                + found.getEntryFirstRep().getResource().getIdElement().getIdPart();
    }

    private static HttpPost changelogPost(String source, String target, boolean async) {
        var parameters = new Parameters();
        parameters.addParameter().setName("source").setValue(new StringType(source));
        parameters.addParameter().setName("target").setValue(new StringType(target));
        var post = new HttpPost(ourServerBase + "/Library/$create-changelog");
        post.addHeader(Constants.HEADER_ACCEPT, "application/fhir+json");
        if (async) {
            post.addHeader(Constants.HEADER_PREFER, Constants.HEADER_PREFER_RESPOND_ASYNC);
        }
        post.setEntity(new StringEntity(ourParser.encodeResourceToString(parameters), FHIR_JSON));
        return post;
    }

    /** Kick off an async changelog and return the Content-Location poll URL. */
    private static String kickOff(String source, String target) throws Exception {
        try (CloseableHttpResponse response = ourHttpClient.execute(changelogPost(source, target, true))) {
            assertEquals(
                    Constants.STATUS_HTTP_202_ACCEPTED,
                    response.getStatusLine().getStatusCode(),
                    "respond-async request should return 202 Accepted");
            var header = response.getFirstHeader(Constants.HEADER_CONTENT_LOCATION);
            assertNotNull(header, "202 response must carry a Content-Location header");
            return header.getValue();
        }
    }

    private record PollResult(int status, String body) {}

    /** Poll until the job leaves the 202 state (or the attempts run out). */
    @SuppressWarnings("java:S2925")
    private static PollResult pollUntilDone(String contentLocation) throws Exception {
        var status = Constants.STATUS_HTTP_202_ACCEPTED;
        String body = null;
        for (var attempt = 0; attempt < 240 && status == Constants.STATUS_HTTP_202_ACCEPTED; attempt++) {
            var get = new HttpGet(contentLocation);
            get.addHeader(Constants.HEADER_ACCEPT, "application/fhir+json");
            try (CloseableHttpResponse pollResponse = ourHttpClient.execute(get)) {
                status = pollResponse.getStatusLine().getStatusCode();
                body = EntityUtils.toString(pollResponse.getEntity(), StandardCharsets.UTF_8);
            }
            if (status == Constants.STATUS_HTTP_202_ACCEPTED) {
                Thread.sleep(250);
            }
        }
        return new PollResult(status, body);
    }

    private static Set<String> pageUrls(Binary binary) throws Exception {
        JsonNode changelog = new ObjectMapper().readTree(new String(binary.getContent(), StandardCharsets.UTF_8));
        var urls = new TreeSet<String>();
        changelog.get("pages").forEach(page -> urls.add(page.get("url").asText()));
        return urls;
    }

    @Test
    void asyncCreateChangelog_returns202ThenPollableBinary_matchingSynchronousResult() throws Exception {
        var targetId = loadFixturesAndGetTargetId();

        var contentLocation = kickOff(SOURCE_ID, targetId);
        assertTrue(
                contentLocation.contains(CreateChangelogAsyncJobStatusProvider.OPERATION_NAME + "?"),
                "Content-Location should point at the $create-changelog-status endpoint: " + contentLocation);

        var result = pollUntilDone(contentLocation);
        assertEquals(Constants.STATUS_HTTP_200_OK, result.status(), "Async job should complete with 200");
        var asyncBinary = ourParser.parseResource(Binary.class, result.body());
        var asyncPages = pageUrls(asyncBinary);
        assertFalse(asyncPages.isEmpty(), "changelog should contain pages");

        // The synchronous path is unchanged and produces the same changelog.
        Binary syncBinary;
        try (CloseableHttpResponse response = ourHttpClient.execute(changelogPost(SOURCE_ID, targetId, false))) {
            assertEquals(Constants.STATUS_HTTP_200_OK, response.getStatusLine().getStatusCode());
            syncBinary = ourParser.parseResource(
                    Binary.class, EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8));
        }
        assertEquals(pageUrls(syncBinary), asyncPages, "async and sync changelogs should have the same pages");
    }

    @Test
    void asyncCreateChangelog_missingSource_surfacesTheSynchronousStatusCode() throws Exception {
        var targetId = loadFixturesAndGetTargetId();

        int syncStatus;
        try (CloseableHttpResponse response =
                ourHttpClient.execute(changelogPost("Library/does-not-exist", targetId, false))) {
            syncStatus = response.getStatusLine().getStatusCode();
        }
        assertEquals(Constants.STATUS_HTTP_404_NOT_FOUND, syncStatus, "sync call should 404 for a missing source");

        var result = pollUntilDone(kickOff("Library/does-not-exist", targetId));
        assertEquals(syncStatus, result.status(), "async poll should surface the same status as the sync call");
        assertTrue(result.body().contains("OperationOutcome"), "failure should be reported as an OperationOutcome");
    }

    @Test
    void createChangelogStatus_unknownJob_returns404() throws Exception {
        var get = new HttpGet(ourServerBase + "/" + CreateChangelogAsyncJobStatusProvider.OPERATION_NAME + "?"
                + AsyncOperationHelper.JOB_ID_PARAM + "=does-not-exist");
        try (CloseableHttpResponse response = ourHttpClient.execute(get)) {
            assertEquals(
                    Constants.STATUS_HTTP_404_NOT_FOUND,
                    response.getStatusLine().getStatusCode(),
                    "Unknown job id should return 404");
        }
    }

    @Test
    void packageStatus_doesNotServeChangelogJobs() throws Exception {
        var targetId = loadFixturesAndGetTargetId();
        var contentLocation = kickOff(SOURCE_ID, targetId);
        var jobQuery = contentLocation.substring(contentLocation.indexOf('?'));

        // Each operation has its own job registry, so a changelog job id is unknown to $package-status.
        var get = new HttpGet(ourServerBase + "/$package-status" + jobQuery);
        try (CloseableHttpResponse response = ourHttpClient.execute(get)) {
            assertEquals(
                    Constants.STATUS_HTTP_404_NOT_FOUND,
                    response.getStatusLine().getStatusCode());
        }
        pollUntilDone(contentLocation);
    }

    @Test
    void asyncCreateChangelog_deniedSynchronously_isAlsoDeniedAsync() throws Exception {
        var targetId = loadFixturesAndGetTargetId();
        // Register only after loading the fixtures so the policy applies to the changelog's reads.
        interceptorService.registerInterceptor(denyInterceptor);

        int syncStatus;
        try (CloseableHttpResponse response = ourHttpClient.execute(changelogPost(SOURCE_ID, targetId, false))) {
            syncStatus = response.getStatusLine().getStatusCode();
        }
        assertEquals(
                Constants.STATUS_HTTP_403_FORBIDDEN,
                syncStatus,
                "synchronous $create-changelog should be denied by the authorization policy");

        // The async job runs under the caller's context, so the policy denies it too.
        var result = pollUntilDone(kickOff(SOURCE_ID, targetId));
        assertNotEquals(
                Constants.STATUS_HTTP_200_OK,
                result.status(),
                "async $create-changelog must not succeed where the synchronous request was denied");
    }
}
