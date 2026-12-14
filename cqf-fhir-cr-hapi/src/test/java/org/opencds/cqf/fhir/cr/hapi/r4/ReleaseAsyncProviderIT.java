package org.opencds.cqf.fhir.cr.hapi.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.interceptor.api.IInterceptorService;
import ca.uhn.fhir.rest.api.Constants;
import java.nio.charset.StandardCharsets;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.util.EntityUtils;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.Enumerations.PublicationStatus;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.StringType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.opencds.cqf.fhir.cr.hapi.common.AsyncOperationHelper;
import org.opencds.cqf.fhir.cr.hapi.common.PackageAsyncJobStatusProvider;
import org.opencds.cqf.fhir.cr.hapi.common.ReleaseAsyncJobStatusProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringExtension;

/**
 * Verifies the FHIR Asynchronous Request Pattern for {@code $release}. Uses the raw HTTP client
 * (rather than the FHIR {@code IGenericClient}) so HTTP status codes and headers are observable.
 */
@ExtendWith(SpringExtension.class)
class ReleaseAsyncProviderIT extends BaseCrR4TestServer {

    private static final ContentType FHIR_JSON = ContentType.create("application/fhir+json", StandardCharsets.UTF_8);
    private static final String SPEC_LIB_REF = "Library/SpecificationLibrary";
    private static final String EXISTING_VERSION = "1.2.3";
    private static final String FORCED_VERSION = "1.2.7";

    @Autowired
    IInterceptorService interceptorService;

    private final PackageAsyncProviderIT.DenyNonSystemReads denyInterceptor =
            new PackageAsyncProviderIT.DenyNonSystemReads();

    @AfterEach
    void removeDenyInterceptor() {
        interceptorService.unregisterInterceptor(denyInterceptor);
    }

    private void loadDraftFixtures() {
        loadBundle("ersd-small-approved-draft-bundle.json");
        readAndLoadResource("artifactAssessment-search-parameter.json");
    }

    private static HttpPost releasePost(
            String id, String version, String versionBehavior, String requireNonExperimental, boolean async) {
        var parameters = new Parameters();
        parameters.addParameter().setName("version").setValue(new StringType(version));
        parameters.addParameter().setName("versionBehavior").setValue(new CodeType(versionBehavior));
        if (requireNonExperimental != null) {
            parameters.addParameter().setName("requireNonExperimental").setValue(new CodeType(requireNonExperimental));
        }
        var post = new HttpPost(ourServerBase + "/" + id + "/$release");
        post.addHeader(Constants.HEADER_ACCEPT, "application/fhir+json");
        if (async) {
            post.addHeader(Constants.HEADER_PREFER, Constants.HEADER_PREFER_RESPOND_ASYNC);
        }
        post.setEntity(new StringEntity(ourParser.encodeResourceToString(parameters), FHIR_JSON));
        return post;
    }

    private static HttpPost release(String id, boolean async) {
        return releasePost(id, FORCED_VERSION, "force", null, async);
    }

    /** Kick off an async release and return the Content-Location poll URL. */
    private static String kickOff(HttpPost post) throws Exception {
        try (CloseableHttpResponse response = ourHttpClient.execute(post)) {
            assertEquals(
                    Constants.STATUS_HTTP_202_ACCEPTED,
                    response.getStatusLine().getStatusCode(),
                    "respond-async request should return 202 Accepted");
            var header = response.getFirstHeader(Constants.HEADER_CONTENT_LOCATION);
            assertNotNull(header, "202 response must carry a Content-Location header");
            return header.getValue();
        }
    }

    private record HttpResult(int status, String body) {}

    private static HttpResult execute(HttpPost post) throws Exception {
        try (CloseableHttpResponse response = ourHttpClient.execute(post)) {
            return new HttpResult(
                    response.getStatusLine().getStatusCode(),
                    EntityUtils.toString(response.getEntity(), StandardCharsets.UTF_8));
        }
    }

    /** Poll until the job leaves the 202 state (or the attempts run out). */
    @SuppressWarnings("java:S2925")
    private static HttpResult pollUntilDone(String contentLocation) throws Exception {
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
        return new HttpResult(status, body);
    }

    private Library releasedLibraryFrom(Bundle result) {
        var location = result.getEntry().stream()
                .map(entry -> entry.getResponse().getLocation())
                .filter(loc -> loc != null && loc.contains(SPEC_LIB_REF))
                .findFirst()
                .orElseThrow(() -> new AssertionError("released bundle should contain " + SPEC_LIB_REF));
        return ourClient.fetchResourceFromUrl(Library.class, location);
    }

    @Test
    void asyncRelease_returns202ThenPollableBundle_andPersistsTheRelease() throws Exception {
        loadDraftFixtures();

        var contentLocation = kickOff(release(SPEC_LIB_REF, true));
        assertTrue(
                contentLocation.contains(ReleaseAsyncJobStatusProvider.OPERATION_NAME + "?"),
                "Content-Location should point at the $release-status endpoint: " + contentLocation);

        var result = pollUntilDone(contentLocation);
        assertEquals(Constants.STATUS_HTTP_200_OK, result.status(), "Async job should complete with 200");
        var bundle = ourParser.parseResource(Bundle.class, result.body());
        assertEquals(Bundle.BundleType.TRANSACTIONRESPONSE, bundle.getType());

        // The release was written by the background job under the caller's request context.
        var released = releasedLibraryFrom(bundle);
        assertEquals(FORCED_VERSION, released.getVersion());
        assertEquals(PublicationStatus.ACTIVE, released.getStatus());
    }

    @Test
    void asyncTypeLevelRelease_withIdParameter_returns202ThenPollableBundle() throws Exception {
        loadDraftFixtures();

        var parameters = new Parameters();
        parameters.addParameter().setName("id").setValue(new StringType("SpecificationLibrary"));
        parameters.addParameter().setName("version").setValue(new StringType(FORCED_VERSION));
        parameters.addParameter().setName("versionBehavior").setValue(new CodeType("force"));
        var post = new HttpPost(ourServerBase + "/Library/$release");
        post.addHeader(Constants.HEADER_ACCEPT, "application/fhir+json");
        post.addHeader(Constants.HEADER_PREFER, Constants.HEADER_PREFER_RESPOND_ASYNC);
        post.setEntity(new StringEntity(ourParser.encodeResourceToString(parameters), FHIR_JSON));

        var result = pollUntilDone(kickOff(post));
        assertEquals(Constants.STATUS_HTTP_200_OK, result.status(), "Async job should complete with 200");
        var released = releasedLibraryFrom(ourParser.parseResource(Bundle.class, result.body()));
        assertEquals(FORCED_VERSION, released.getVersion());
        assertEquals(PublicationStatus.ACTIVE, released.getStatus());
    }

    @Test
    void syncRelease_isUnchanged() throws Exception {
        loadDraftFixtures();

        var result = execute(release(SPEC_LIB_REF, false));
        assertEquals(Constants.STATUS_HTTP_200_OK, result.status());
        var released = releasedLibraryFrom(ourParser.parseResource(Bundle.class, result.body()));
        assertEquals(FORCED_VERSION, released.getVersion());
        assertEquals(PublicationStatus.ACTIVE, released.getStatus());
    }

    @Test
    void asyncRelease_validationFailure_surfacesTheSynchronousStatusCode() throws Exception {
        // SpecificationLibrary2 is not experimental but has experimental components, so a release
        // with requireNonExperimental=error is rejected.
        loadBundle("ersd-small-approved-draft-non-experimental-with-experimental-comp-bundle.json");
        readAndLoadResource("artifactAssessment-search-parameter.json");
        var id = SPEC_LIB_REF + "2";

        var sync = execute(releasePost(id, EXISTING_VERSION, "default", "error", false));
        assertEquals(Constants.STATUS_HTTP_422_UNPROCESSABLE_ENTITY, sync.status(), "sync release should be rejected");

        var result = pollUntilDone(kickOff(releasePost(id, EXISTING_VERSION, "default", "error", true)));
        assertEquals(sync.status(), result.status(), "async poll should surface the same status as the sync call");
        assertTrue(result.body().contains("OperationOutcome"), "failure should be reported as an OperationOutcome");
        assertTrue(result.body().contains("not Experimental"), "failure should carry the release error message");
    }

    @Test
    void releaseStatus_unknownJob_returns404() throws Exception {
        var get = new HttpGet(ourServerBase + "/" + ReleaseAsyncJobStatusProvider.OPERATION_NAME + "?"
                + AsyncOperationHelper.JOB_ID_PARAM + "=does-not-exist");
        try (CloseableHttpResponse response = ourHttpClient.execute(get)) {
            assertEquals(
                    Constants.STATUS_HTTP_404_NOT_FOUND,
                    response.getStatusLine().getStatusCode(),
                    "Unknown job id should return 404");
        }
    }

    @Test
    void packageStatus_doesNotServeReleaseJobs() throws Exception {
        loadDraftFixtures();
        var contentLocation = kickOff(release(SPEC_LIB_REF, true));
        var jobQuery = contentLocation.substring(contentLocation.indexOf('?'));

        // Each operation has its own job registry, so a release job id is unknown to $package-status.
        var get = new HttpGet(ourServerBase + "/" + PackageAsyncJobStatusProvider.OPERATION_NAME + jobQuery);
        try (CloseableHttpResponse response = ourHttpClient.execute(get)) {
            assertEquals(
                    Constants.STATUS_HTTP_404_NOT_FOUND,
                    response.getStatusLine().getStatusCode());
        }
        pollUntilDone(contentLocation);
    }

    @Test
    void asyncRelease_deniedSynchronously_isAlsoDeniedAsync() throws Exception {
        loadDraftFixtures();
        // Register only after loading the fixtures so the policy applies to the release's reads.
        interceptorService.registerInterceptor(denyInterceptor);

        var sync = execute(release(SPEC_LIB_REF, false));
        assertEquals(
                Constants.STATUS_HTTP_403_FORBIDDEN,
                sync.status(),
                "synchronous $release should be denied by the authorization policy");

        // The async job runs under the caller's context, so the policy denies it too.
        var result = pollUntilDone(kickOff(release(SPEC_LIB_REF, true)));
        assertNotEquals(
                Constants.STATUS_HTTP_200_OK,
                result.status(),
                "async $release must not succeed where the synchronous request was denied");
    }
}
