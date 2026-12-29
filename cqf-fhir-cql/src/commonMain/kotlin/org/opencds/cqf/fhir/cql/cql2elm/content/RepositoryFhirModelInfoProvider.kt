package org.opencds.cqf.fhir.cql.cql2elm.content

import io.github.oshai.kotlinlogging.KotlinLogging
import org.hl7.cql.model.ModelIdentifier
import org.hl7.elm.r1.VersionedIdentifier
import org.hl7.elm_modelinfo.r1.ModelInfo
import org.hl7.elm_modelinfo.r1.serializing.parseModelInfoXml
import org.opencds.cqf.fhir.context.FhirContext
import org.opencds.cqf.fhir.cql.cql2elm.util.LibraryVersionSelector
import org.opencds.cqf.fhir.instance.model.api.IBaseResource
import org.opencds.cqf.fhir.repository.IRepository
import org.opencds.cqf.fhir.rest.param.StringParam
import org.opencds.cqf.fhir.rest.param.TokenParam
import org.opencds.cqf.fhir.utility.searchResources

private val logger = KotlinLogging.logger {}

class RepositoryFhirModelInfoProvider(
    protected val repository: IRepository,
    private val libraryVersionSelector: LibraryVersionSelector,
) : BaseFhirModelInfoProvider(repository.fhirContext()) {
    val fhirContext: FhirContext = repository.fhirContext()

    override fun load(modelIdentifier: ModelIdentifier): ModelInfo? {
        val content = getModelInfoContent(modelIdentifier, ModelInfoContentType.XML)
        if (content == null) {
            logger.error { "Unable to locate model info content for ${modelIdentifier.id}" }
            return null
        }

        try {
            return parseModelInfoXml(content)
        } catch (e: Exception) {
            logger.error {
                "Error encountered while loading model info for ${modelIdentifier.id}: ${e.message}"
            }
            return null
        }
    }

    @Suppress("PARAMETER_NAME_CHANGED_ON_OVERRIDE")
    public override fun getLibrary(modelIdentifier: ModelIdentifier): IBaseResource? {
        val libraryIdentifier = toLibraryIdentifier(modelIdentifier)

        // TODO: Support lookup by URL...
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

    protected fun toLibraryIdentifier(modelIdentifier: ModelIdentifier): VersionedIdentifier {
        return VersionedIdentifier()
            .withSystem(modelIdentifier.system)
            .withId(modelIdentifier.id)
            .withVersion(modelIdentifier.version)
    }
}
