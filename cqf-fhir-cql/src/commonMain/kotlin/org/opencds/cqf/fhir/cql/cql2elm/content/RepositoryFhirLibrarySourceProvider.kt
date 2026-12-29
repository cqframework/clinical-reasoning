package org.opencds.cqf.fhir.cql.cql2elm.content

import org.hl7.elm.r1.VersionedIdentifier
import org.opencds.cqf.fhir.context.FhirContext
import org.opencds.cqf.fhir.cql.cql2elm.util.LibraryVersionSelector
import org.opencds.cqf.fhir.instance.model.api.IBaseResource
import org.opencds.cqf.fhir.repository.IRepository
import org.opencds.cqf.fhir.rest.param.StringParam
import org.opencds.cqf.fhir.rest.param.TokenParam
import org.opencds.cqf.fhir.utility.searchResources

class RepositoryFhirLibrarySourceProvider(
    protected val repository: IRepository,
    private val libraryVersionSelector: LibraryVersionSelector,
) : BaseFhirLibrarySourceProvider(repository.fhirContext()) {
    protected val fhirContext: FhirContext = repository.fhirContext()

    override fun getLibrary(libraryIdentifier: VersionedIdentifier): IBaseResource? {
        val name = libraryIdentifier.id ?: return null
        val version = libraryIdentifier.version

        val searchParameters = buildMap {
            put("name", listOf(listOf(StringParam(name))))
            if (!version.isNullOrEmpty()) {
                put("version", listOf(listOf(TokenParam(version))))
            }
        }

        val libraries = repository.searchResources("Library", searchParameters, emptyMap()).toList()

        return this.libraryVersionSelector.select(libraryIdentifier, libraries)
    }
}
