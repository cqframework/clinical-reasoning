package org.opencds.cqf.fhir.cql

import ca.uhn.fhir.repository.IRepository
import org.cqframework.cql.cql2elm.LibraryManager
import org.hl7.fhir.instance.model.api.IBaseBundle
import org.opencds.cqf.cql.engine.execution.CqlEngine
import org.opencds.cqf.cql.engine.terminology.TerminologyProvider
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveDecorator

/**
 * The parts of an engine that do not depend on whose data is evaluated: compiled libraries, model
 * info and terminology. Build it once and share it between engines, one engine at a time; it is not
 * thread-safe.
 */
class KnowledgeEnvironment(
    val libraryManager: LibraryManager,
    val terminologyProvider: TerminologyProvider,
    val settings: EvaluationSettings,
) {
    companion object {
        /** Resolves libraries, model info and value sets from [repository]. */
        @JvmStatic
        @JvmOverloads
        fun forRepository(
            repository: IRepository,
            settings: EvaluationSettings = EvaluationSettings.default,
        ): KnowledgeEnvironment = Engines.buildKnowledge(repository, settings)
    }
}

/**
 * Creates engines that share one [KnowledgeEnvironment]. Only the data provider and the engine are
 * new for each call, which makes an engine per member affordable when each member's data arrives
 * separately.
 */
class CqlEngineFactory
@JvmOverloads
constructor(
    private val knowledge: KnowledgeEnvironment,
    private val decorators: List<RetrieveDecorator> = emptyList(),
) {
    /** An engine over [data], plus [additionalData] if given. Decorators apply in list order. */
    @JvmOverloads
    fun engineFor(data: IRepository, additionalData: IBaseBundle? = null): CqlEngine =
        Engines.createEngine(knowledge, data, additionalData, decorators)
}
