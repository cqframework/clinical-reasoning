package org.opencds.cqf.fhir.cr.hapi.r4.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import org.hl7.fhir.r4.model.BooleanType;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.Endpoint;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.Parameters.ParametersParameterComponent;
import org.hl7.fhir.r4.model.StringType;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.opencds.cqf.fhir.cr.hapi.common.AsyncOperationHelper;
import org.opencds.cqf.fhir.cr.hapi.common.ILibraryProcessorFactory;
import org.opencds.cqf.fhir.cr.library.LibraryProcessor;
import org.opencds.cqf.fhir.utility.monad.Either3;

class LibraryReleaseProviderTest {

    @Test
    @SuppressWarnings("unchecked")
    void instanceRelease_delegatesToAsyncHelper_withWorkThatRunsAgainstTheSuppliedRequest() {
        var factory = mock(ILibraryProcessorFactory.class);
        var processor = mock(LibraryProcessor.class);
        var helper = mock(AsyncOperationHelper.class);
        var released = new Bundle();
        var liveRequest = mock(RequestDetails.class);
        var workerRequest = mock(RequestDetails.class);
        var endpoint = new Endpoint().setAddress("http://tx.example.org/fhir");
        when(factory.create(workerRequest)).thenReturn(processor);
        when(processor.releaseLibrary(any(Either3.class), any(Parameters.class)))
                .thenReturn(released);

        new LibraryReleaseProvider(factory, helper)
                .releaseLibrary(
                        new IdType("Library/lib"),
                        new StringType("1.2.3"),
                        new CodeType("force"),
                        new BooleanType(true),
                        new CodeType("error"),
                        new ParametersParameterComponent().setResource(endpoint),
                        "label",
                        liveRequest);

        var workCaptor = ArgumentCaptor.forClass(Function.class);
        verify(helper).executeOrRespondAsync(eq(liveRequest), workCaptor.capture());
        // Nothing is processed until the helper runs the work.
        verify(factory, never()).create(any());

        // The helper may hand the work a detached copy of the request; the work must use that copy.
        var result = ((Function<RequestDetails, IBaseResource>) workCaptor.getValue()).apply(workerRequest);
        assertSame(released, result);

        var idCaptor = ArgumentCaptor.forClass(Either3.class);
        var paramsCaptor = ArgumentCaptor.forClass(Parameters.class);
        verify(processor).releaseLibrary(idCaptor.capture(), paramsCaptor.capture());
        assertEquals("Library/lib", idOf(idCaptor.getValue()));
        var params = paramsCaptor.getValue();
        assertEquals("1.2.3", params.getParameter("version").getValue().primitiveValue());
        assertEquals("force", params.getParameter("versionBehavior").getValue().primitiveValue());
        assertEquals(
                "true", params.getParameter("latestFromTxServer").getValue().primitiveValue());
        assertEquals(
                "error",
                params.getParameter("requireNonExperimental").getValue().primitiveValue());
        assertEquals("label", params.getParameter("releaseLabel").getValue().primitiveValue());
        assertSame(endpoint, params.getParameter("terminologyEndpoint").getResource());
    }

    @Test
    @SuppressWarnings("unchecked")
    void typeRelease_resolvesStringIdAgainstLibrary_andOmitsAbsentParameters() {
        var factory = mock(ILibraryProcessorFactory.class);
        var processor = mock(LibraryProcessor.class);
        var helper = mock(AsyncOperationHelper.class);
        var requestDetails = mock(RequestDetails.class);
        when(factory.create(requestDetails)).thenReturn(processor);

        new LibraryReleaseProvider(factory, helper)
                .releaseLibrary(new StringType("lib"), null, null, null, null, null, null, requestDetails);

        var workCaptor = ArgumentCaptor.forClass(Function.class);
        verify(helper).executeOrRespondAsync(eq(requestDetails), workCaptor.capture());
        ((Function<RequestDetails, IBaseResource>) workCaptor.getValue()).apply(requestDetails);

        var idCaptor = ArgumentCaptor.forClass(Either3.class);
        var paramsCaptor = ArgumentCaptor.forClass(Parameters.class);
        verify(processor).releaseLibrary(idCaptor.capture(), paramsCaptor.capture());
        assertEquals("Library/lib", idOf(idCaptor.getValue()));
        assertFalse(paramsCaptor.getValue().hasParameter());
    }

    @Test
    void singleArgConstructor_servesSynchronously_whenAsyncIsRequested() {
        var factory = mock(ILibraryProcessorFactory.class);
        var processor = mock(LibraryProcessor.class);
        var released = new Bundle();
        var requestDetails = mock(RequestDetails.class);
        var server = mock(IRestfulServerDefaults.class);
        when(requestDetails.getHeader(Constants.HEADER_PREFER)).thenReturn(Constants.HEADER_PREFER_RESPOND_ASYNC);
        when(requestDetails.getServer()).thenReturn(server);
        when(factory.create(requestDetails)).thenReturn(processor);
        when(processor.releaseLibrary(any(Either3.class), any(Parameters.class)))
                .thenReturn(released);

        try (MockedStatic<RestfulServerUtils> util = mockStatic(RestfulServerUtils.class)) {
            new LibraryReleaseProvider(factory)
                    .releaseLibrary(new IdType("Library/lib"), null, null, null, null, null, null, requestDetails);

            util.verify(() -> RestfulServerUtils.streamResponseAsResource(
                    eq(server),
                    eq(released),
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
