package org.opencds.cqf.fhir.cql.cql2elm.content

import kotlinx.io.Buffer
import kotlinx.io.Source
import org.hl7.cql.model.ModelIdentifier
import org.hl7.cql.model.ModelInfoProvider
import org.hl7.elm_modelinfo.r1.ModelInfo
import org.hl7.elm_modelinfo.r1.serializing.parseModelInfoXml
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
abstract class BaseFhirModelInfoProvider protected constructor(fhirContext: FhirContext) :
    ModelInfoProvider {
    private val fhirPath = FhirPathCache.cachedForContext(fhirContext)

    override fun load(modelIdentifier: ModelIdentifier): ModelInfo? {
        val content = getModelInfoContent(modelIdentifier, ModelInfoContentType.XML)
        return content?.let { parseModelInfoXml(it) }
    }

    protected fun getModelInfoContent(
        modelIdentifier: ModelIdentifier,
        modelInfoContentType: ModelInfoContentType,
    ): Source? {
        val library = this.getLibrary(modelIdentifier) ?: return null

        return this.getContentStream(library, modelInfoContentType.mimeType())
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

    protected abstract fun getLibrary(libraryIdentifier: ModelIdentifier): IBaseResource?
}
