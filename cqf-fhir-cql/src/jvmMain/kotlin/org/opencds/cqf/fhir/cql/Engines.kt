package org.opencds.cqf.fhir.cql

import ca.uhn.fhir.context.FhirContext
import ca.uhn.fhir.repository.IRepository
import org.hl7.fhir.instance.model.api.IBaseBundle
import org.opencds.cqf.cql.engine.execution.CqlEngine
import org.opencds.cqf.cql.engine.fhir.converter.FhirTypeConverterFactory
import org.opencds.cqf.fhir.cql.engine.parameters.CqlFhirParametersConverter
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveDecorator
import org.opencds.cqf.fhir.utility.adapter.IAdapterFactory

object Engines {

    /**
     * An engine whose knowledge and data both come from [repository]. To create many engines over
     * the same knowledge, or to replace any part, use a [CqlEngineFactory].
     */
    @JvmStatic
    @JvmOverloads
    fun forRepository(
        repository: IRepository,
        settings: EvaluationSettings = EvaluationSettings.default,
        additionalData: IBaseBundle? = null,
        decorators: List<RetrieveDecorator> = emptyList(),
    ): CqlEngine =
        RepositoryEngineFactoryProvider(decorators)
            .engineFactory(repository, settings, additionalData)
            .engineFor(null)

    @JvmStatic
    fun getCqlFhirParametersConverter(fhirContext: FhirContext): CqlFhirParametersConverter {
        val fhirTypeConverter = FhirTypeConverterFactory().create(fhirContext.version.version)
        return CqlFhirParametersConverter(
            fhirContext,
            IAdapterFactory.forFhirContext(fhirContext),
            fhirTypeConverter,
        )
    }
}
