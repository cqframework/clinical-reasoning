package org.opencds.cqf.fhir.cql.cql2elm.content

import kotlinx.io.Buffer
import kotlinx.io.Source
import org.cqframework.cql.cql2elm.LibraryContentType
import org.cqframework.cql.cql2elm.LibrarySourceProvider
import org.hl7.elm.r1.VersionedIdentifier
import org.opencds.cqf.fhir.context.FhirContext
import org.opencds.cqf.fhir.fhirpath.evaluate
import org.opencds.cqf.fhir.fhirpath.evaluateFirst
import org.opencds.cqf.fhir.instance.model.api.IBaseResource
import org.opencds.cqf.fhir.instance.model.api.IPrimitiveType
import org.opencds.cqf.fhir.utility.FhirPathCache

/**
 * This class implements logic for extracting content from a FHIR Library resource and provides an
 * extension point for implementing the fetch of a FHIR library matching a specific identifier.
 */
abstract class BaseFhirLibrarySourceProvider protected constructor(fhirContext: FhirContext) :
    LibrarySourceProvider {
    private val fhirPath = FhirPathCache.cachedForContext(fhirContext)

    @Suppress("PARAMETER_NAME_CHANGED_ON_OVERRIDE")
    override fun getLibraryContent(
        libraryIdentifier: VersionedIdentifier,
        libraryContentType: LibraryContentType,
    ): Source? {
        val library = this.getLibrary(libraryIdentifier) ?: return null

        return this.getContentStream(library, libraryContentType.mimeType())
    }

    protected fun getContentStream(library: IBaseResource, contentType: String?): Source? {
        val attachment =
            fhirPath.evaluate(library, "content").firstOrNull {
                val type = fhirPath.evaluateFirst(it, "contentType") as? IPrimitiveType<*>
                type?.getValueAsString() == contentType
            } ?: return null

        val data = fhirPath.evaluateFirst(attachment, "data") as? IPrimitiveType<*>
        return (data?.getValue() as? ByteArray)?.let { Buffer().apply { write(it) } }
    }

    override fun getLibrarySource(libraryIdentifier: VersionedIdentifier): Source? {
        return getLibraryContent(libraryIdentifier, LibraryContentType.CQL)
    }

    protected abstract fun getLibrary(libraryIdentifier: VersionedIdentifier): IBaseResource?
}
