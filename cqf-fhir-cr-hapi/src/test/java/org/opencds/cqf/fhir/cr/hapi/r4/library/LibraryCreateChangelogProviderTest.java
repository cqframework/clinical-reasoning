package org.opencds.cqf.fhir.cr.hapi.r4.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ca.uhn.fhir.rest.api.Constants;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import ca.uhn.fhir.rest.server.IRestfulServerDefaults;
import ca.uhn.fhir.rest.server.RestfulServerUtils;
import java.util.function.Function;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.r4.model.Binary;
import org.hl7.fhir.r4.model.Endpoint;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.opencds.cqf.fhir.cr.hapi.common.AsyncOperationHelper;
import org.opencds.cqf.fhir.cr.hapi.common.ILibraryProcessorFactory;
import org.opencds.cqf.fhir.cr.library.LibraryProcessor;
import org.opencds.cqf.fhir.utility.monad.Either3;

class LibraryCreateChangelogProviderTest {

    @Test
    @SuppressWarnings("unchecked")
    void delegatesToAsyncHelper_withWorkThatRunsAgainstTheSuppliedRequest() {
        var factory = mock(ILibraryProcessorFactory.class);
        var processor = mock(LibraryProcessor.class);
        var helper = mock(AsyncOperationHelper.class);
        var endpoint = new Endpoint();
        var changelog = new Binary();
        var liveRequest = mock(RequestDetails.class);
        var workerRequest = mock(RequestDetails.class);
        when(factory.create(workerRequest)).thenReturn(processor);
        when(processor.createChangelog(any(), any(), eq(endpoint))).thenReturn(changelog);

        new LibraryCreateChangelogProvider(factory, helper)
                .libraryCreateChangelog(liveRequest, "Library/source", "target", endpoint);

        var workCaptor = ArgumentCaptor.forClass(Function.class);
        verify(helper).executeOrRespondAsync(eq(liveRequest), workCaptor.capture());
        // Ids are resolved up front, but nothing is processed until the helper runs the work.
        verify(factory, never()).create(any());

        // The helper may hand the work a detached copy of the request; the work must use that copy.
        var result = ((Function<RequestDetails, IBaseResource>) workCaptor.getValue()).apply(workerRequest);
        assertSame(changelog, result);

        var sourceCaptor = ArgumentCaptor.forClass(Either3.class);
        var targetCaptor = ArgumentCaptor.forClass(Either3.class);
        verify(processor).createChangelog(sourceCaptor.capture(), targetCaptor.capture(), eq(endpoint));
        assertEquals("Library/source", idOf(sourceCaptor.getValue()));
        assertEquals("Library/target", idOf(targetCaptor.getValue()));
    }

    @Test
    void singleArgConstructor_servesSynchronously_whenAsyncIsRequested() {
        var factory = mock(ILibraryProcessorFactory.class);
        var processor = mock(LibraryProcessor.class);
        var changelog = new Binary();
        var requestDetails = mock(RequestDetails.class);
        var server = mock(IRestfulServerDefaults.class);
        when(requestDetails.getHeader(Constants.HEADER_PREFER)).thenReturn(Constants.HEADER_PREFER_RESPOND_ASYNC);
        when(requestDetails.getServer()).thenReturn(server);
        when(factory.create(requestDetails)).thenReturn(processor);
        when(processor.createChangelog(any(), any(), any())).thenReturn(changelog);

        try (MockedStatic<RestfulServerUtils> util = mockStatic(RestfulServerUtils.class)) {
            new LibraryCreateChangelogProvider(factory)
                    .libraryCreateChangelog(requestDetails, "Library/source", "Library/target", null);

            util.verify(() -> RestfulServerUtils.streamResponseAsResource(
                    eq(server),
                    eq(changelog),
                    any(),
                    eq(Constants.STATUS_HTTP_200_OK),
                    eq(false),
                    eq(false),
                    eq(requestDetails)));
        }
    }

    private static String idOf(Either3<?, ?, ?> library) {
        return ((IIdType) library.middleOrThrow()).toUnqualifiedVersionless().getValue();
    }
}
