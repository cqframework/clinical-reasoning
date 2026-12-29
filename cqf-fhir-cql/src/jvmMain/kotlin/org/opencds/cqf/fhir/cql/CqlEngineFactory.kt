package org.opencds.cqf.fhir.cql

import ca.uhn.fhir.repository.IRepository
import org.hl7.fhir.instance.model.api.IBaseBundle
import org.opencds.cqf.cql.engine.debug.DebugMap
import org.opencds.cqf.cql.engine.execution.CqlEngine
import org.opencds.cqf.cql.engine.execution.Environment
import org.opencds.cqf.cql.engine.terminology.TerminologyProvider
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveCachingDataProvider
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveDecorator
import org.opencds.cqf.fhir.utility.Constants

/** Creates the engines for one run. Not thread-safe unless an implementation says so. */
fun interface EngineFactory {
    /**
     * An engine over the subject's data with its context set to the subject, or, when [subject] is
     * null, one with no context yet that the caller switches between subjects.
     */
    fun engineFor(subject: Subject?): CqlEngine
}

/**
 * Creates engines that share one [KnowledgeEnvironment]. Only the data provider and the engine are
 * new for each call, which makes an engine per member affordable when each member's data arrives
 * separately. [decorators] wrap the data provider in list order, so the last one is outermost.
 */
class CqlEngineFactory
@JvmOverloads
constructor(
    private val knowledge: KnowledgeEnvironment,
    private val data: SubjectDataSource,
    private val decorators: List<RetrieveDecorator> = emptyList(),
    private val options: CqlEngineOptions = CqlEngineOptions.defaultOptions(),
) : EngineFactory {

    override fun engineFor(subject: Subject?): CqlEngine {
        val dataProvider =
            decorators.fold(data.forSubject(subject)) { inner, decorator ->
                decorator.decorate(inner)
            }
        val environment =
            Environment(
                knowledge.libraryManager,
                mutableMapOf(Constants.FHIR_MODEL_URI to dataProvider),
                knowledge.terminologyProvider,
            )
        val engine = CqlEngine(environment, options.options)

        // Precedence: explicit debugMap > isDebugLoggingEnabled > none
        if (options.debugMap != null) {
            engine.state.debugMap = options.debugMap
        } else if (options.isDebugLoggingEnabled) {
            engine.state.debugMap = DebugMap().apply { isLoggingEnabled = true }
        }
        if (subject != null) {
            engine.state.setContextValue(subject.type, subject.id)
        }
        return engine
    }
}

/**
 * How a service that is given its repository with each request gets its engines. Inject one to
 * change where terminology or data comes from, or to add caching, timing or tracing.
 */
fun interface EngineFactoryProvider {
    fun engineFactory(
        repository: IRepository,
        settings: EvaluationSettings,
        additionalData: IBaseBundle?,
    ): EngineFactory
}

/**
 * Takes knowledge and data from the request's repository.
 *
 * @param decorators applied to every engine. By default, retrieves are cached within a subject,
 *   which assumes that data does not change while a request is evaluated.
 * @param terminology used instead of the repository's value sets, if given. It is shared between
 *   requests, so it must be thread-safe.
 */
class RepositoryEngineFactoryProvider
@JvmOverloads
constructor(
    private val decorators: List<RetrieveDecorator> =
        listOf(RetrieveDecorator(::RetrieveCachingDataProvider)),
    private val terminology: TerminologyProvider? = null,
) : EngineFactoryProvider {

    override fun engineFactory(
        repository: IRepository,
        settings: EvaluationSettings,
        additionalData: IBaseBundle?,
    ): EngineFactory {
        val knowledge =
            KnowledgeEnvironment.builder(repository.fhirContext().version.version)
                .settings(settings)
                .repository(repository)
                .apply { terminology?.let(::terminology) }
                .build()
        return CqlEngineFactory(
            knowledge,
            SubjectDataSource.forRepository(
                repository,
                knowledge.terminologyProvider,
                settings.retrieveSettings,
                additionalData,
            ),
            decorators,
            settings.cqlOptions.cqlEngineOptions,
        )
    }
}
