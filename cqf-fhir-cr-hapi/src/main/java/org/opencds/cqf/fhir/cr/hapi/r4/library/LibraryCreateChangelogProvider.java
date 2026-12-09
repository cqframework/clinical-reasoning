package org.opencds.cqf.fhir.cr.hapi.r4.library;

import static org.opencds.cqf.fhir.cr.hapi.common.IdHelper.getIdType;

import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.model.api.annotation.Description;
import ca.uhn.fhir.rest.annotation.Operation;
import ca.uhn.fhir.rest.annotation.OperationParam;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import ca.uhn.fhir.rest.server.exceptions.UnprocessableEntityException;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.r4.model.Endpoint;
import org.hl7.fhir.r4.model.Library;
import org.opencds.cqf.fhir.cr.hapi.common.AsyncOperationHelper;
import org.opencds.cqf.fhir.cr.hapi.common.CreateChangelogAsyncJobStatusProvider;
import org.opencds.cqf.fhir.cr.hapi.common.ILibraryProcessorFactory;
import org.opencds.cqf.fhir.utility.monad.Eithers;

public class LibraryCreateChangelogProvider {

    private final ILibraryProcessorFactory libraryProcessorFactory;
    private final AsyncOperationHelper asyncHelper;

    private final FhirVersionEnum fhirVersion;

    public LibraryCreateChangelogProvider(ILibraryProcessorFactory libraryProcessorFactory) {
        this(libraryProcessorFactory, AsyncOperationHelper.disabled());
    }

    public LibraryCreateChangelogProvider(
            ILibraryProcessorFactory libraryProcessorFactory, AsyncOperationHelper asyncHelper) {
        this.libraryProcessorFactory = libraryProcessorFactory;
        this.asyncHelper = asyncHelper;
        this.fhirVersion = FhirVersionEnum.R4;
    }

    /**
     * Creates a changelog describing the differences between two versions of a Library, in a form
     * which can be easily rendered into a table. The result is a {@code Binary} holding the changelog
     * JSON.
     *
     * <p>Honors the FHIR Asynchronous Request Pattern: when the request carries
     * {@code Prefer: respond-async} the operation returns {@code 202 Accepted} with a
     * {@code Content-Location} header pointing at {@code $create-changelog-status} and runs in the
     * background; otherwise it responds synchronously.
     *
     * @param requestDetails the details (such as tenant) of this request. Usually autopopulated by HAPI.
     * @param source the id of the source (original) Library.
     * @param target the id of the target (changed) Library.
     * @param terminologyEndpoint the FHIR {@link Endpoint} to use to access terminology referenced by
     *     the Libraries.
     */
    @Operation(
            name = CreateChangelogAsyncJobStatusProvider.CREATE_CHANGELOG_OPERATION,
            idempotent = true,
            global = true,
            type = Library.class,
            manualResponse = true)
    @Description(
            shortDefinition = CreateChangelogAsyncJobStatusProvider.CREATE_CHANGELOG_OPERATION,
            value = "Create a changelog object which can be easily rendered into a table")
    public void libraryCreateChangelog(
            RequestDetails requestDetails,
            @OperationParam(name = "source") String source,
            @OperationParam(name = "target") String target,
            @OperationParam(name = "terminologyEndpoint") Endpoint terminologyEndpoint)
            throws UnprocessableEntityException, ResourceNotFoundException {
        IIdType sourceId = getIdType(fhirVersion, "Library", source);
        IIdType targetId = getIdType(fhirVersion, "Library", target);

        asyncHelper.executeOrRespondAsync(
                requestDetails,
                rd -> libraryProcessorFactory
                        .create(rd)
                        .createChangelog(
                                Eithers.for3(null, sourceId, null),
                                Eithers.for3(null, targetId, null),
                                terminologyEndpoint));
    }
}
