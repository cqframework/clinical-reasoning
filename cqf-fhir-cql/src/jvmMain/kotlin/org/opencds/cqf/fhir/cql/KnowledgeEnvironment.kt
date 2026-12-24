package org.opencds.cqf.fhir.cql

import ca.uhn.fhir.context.FhirVersionEnum
import ca.uhn.fhir.repository.IRepository
import org.cqframework.cql.cql2elm.LibraryManager
import org.cqframework.cql.cql2elm.LibrarySourceProvider
import org.cqframework.cql.cql2elm.ModelManager
import org.cqframework.cql.cql2elm.quick.FhirLibrarySourceProvider
import org.cqframework.fhir.npm.ILibraryReader
import org.cqframework.fhir.npm.LibraryLoader
import org.cqframework.fhir.npm.NpmLibrarySourceProvider
import org.cqframework.fhir.npm.NpmModelInfoProvider
import org.cqframework.fhir.utilities.LoggerAdapter
import org.hl7.cql.model.ModelInfoProvider
import org.hl7.cql.model.NamespaceInfo
import org.opencds.cqf.cql.engine.model.ModelResolver
import org.opencds.cqf.cql.engine.terminology.TerminologyProvider
import org.opencds.cqf.fhir.cql.cql2elm.content.RepositoryFhirLibrarySourceProvider
import org.opencds.cqf.fhir.cql.cql2elm.content.RepositoryFhirModelInfoProvider
import org.opencds.cqf.fhir.cql.cql2elm.util.LibraryVersionSelector
import org.opencds.cqf.fhir.cql.engine.terminology.RepositoryTerminologyProvider
import org.opencds.cqf.fhir.utility.adapter.IAdapterFactory
import org.opencds.cqf.fhir.utility.model.FhirModelResolverCache
import org.slf4j.LoggerFactory

/**
 * The parts of an engine that do not depend on whose data is evaluated: compiled libraries, model
 * info and terminology. Build it once and share it between engines, one engine at a time; it is not
 * thread-safe.
 */
class KnowledgeEnvironment
private constructor(
    val libraryManager: LibraryManager,
    val terminologyProvider: TerminologyProvider,
    val modelResolver: ModelResolver,
) {
    /**
     * Collects the sources of knowledge. Library sources are asked in this order: those added here,
     * those in the settings, the libraries embedded in the translator, the repository, and the
     * settings' NPM packages.
     */
    class Builder internal constructor(private val fhirVersion: FhirVersionEnum) {
        private var settings: EvaluationSettings = EvaluationSettings.default
        private var repository: IRepository? = null
        private var terminology: TerminologyProvider? = null
        private val librarySources = mutableListOf<LibrarySourceProvider>()
        private val modelInfo = mutableListOf<ModelInfoProvider>()
        private val namespaces = mutableListOf<NamespaceInfo>()

        /** Compiler options, caches, and any sources and namespaces the settings carry. */
        fun settings(settings: EvaluationSettings) = apply { this.settings = settings }

        /**
         * Resolves libraries, model info and, unless [terminology] is given, value sets from it.
         */
        fun repository(repository: IRepository) = apply { this.repository = repository }

        /** Used instead of the repository's value sets, such as for expansions already in hand. */
        fun terminology(terminology: TerminologyProvider) = apply { this.terminology = terminology }

        fun librarySource(provider: LibrarySourceProvider) = apply { librarySources.add(provider) }

        fun modelInfo(provider: ModelInfoProvider) = apply { modelInfo.add(provider) }

        fun namespace(namespace: NamespaceInfo) = apply { namespaces.add(namespace) }

        fun build(): KnowledgeEnvironment {
            val terminologyProvider =
                terminology
                    ?: RepositoryTerminologyProvider(
                        checkNotNull(repository) {
                            "KnowledgeEnvironment needs a terminology provider or a repository"
                        },
                        settings.valueSetCache,
                        settings.terminologySettings,
                    )
            val modelManager = settings.modelCache?.let { ModelManager(it) } ?: ModelManager()
            val libraryManager =
                LibraryManager(
                    modelManager,
                    settings.cqlOptions.cqlCompilerOptions,
                    settings.libraryCache,
                )

            registerLibrarySources(libraryManager)
            registerModelInfo(modelManager)
            registerNpmSupport(libraryManager, modelManager)

            // This allows for namespaces to be manually registered downstream.
            // Ideally we don't need to do this at all and can determine what namespaces are
            // required from the library.
            // This will require more work in the CQL engine to accommodate.
            settings.registeredNamespaces.forEach { (name, uri) ->
                libraryManager.namespaceManager.ensureNamespaceRegistered(NamespaceInfo(name, uri))
            }
            namespaces.forEach(libraryManager.namespaceManager::ensureNamespaceRegistered)

            return KnowledgeEnvironment(
                libraryManager,
                terminologyProvider,
                FhirModelResolverCache.resolverForVersion(fhirVersion),
            )
        }

        private fun registerLibrarySources(manager: LibraryManager) {
            val loader = manager.librarySourceLoader
            loader.clearProviders()
            librarySources.forEach(loader::registerProvider)
            settings.librarySourceProviders.forEach(loader::registerProvider)
            if (settings.cqlOptions.useEmbeddedLibraries()) {
                loader.registerProvider(FhirLibrarySourceProvider())
            }
            repository?.let {
                val adapterFactory = IAdapterFactory.forFhirContext(it.fhirContext())
                loader.registerProvider(
                    RepositoryFhirLibrarySourceProvider(
                        it,
                        adapterFactory,
                        LibraryVersionSelector(adapterFactory),
                    )
                )
            }
        }

        // TODO: Add a 'useEmbeddedModelInfo' setting?
        private fun registerModelInfo(manager: ModelManager) {
            val loader = manager.modelInfoLoader
            modelInfo.forEach(loader::registerModelInfoProvider)
            repository?.let {
                val adapterFactory = IAdapterFactory.forFhirContext(it.fhirContext())
                loader.registerModelInfoProvider(
                    RepositoryFhirModelInfoProvider(
                        it,
                        adapterFactory,
                        LibraryVersionSelector(adapterFactory),
                    )
                )
            }
        }

        private fun registerNpmSupport(libraryManager: LibraryManager, modelManager: ModelManager) {
            val npmProcessor = settings.npmProcessor
            val igContext = npmProcessor?.igContext ?: return

            val reader: ILibraryReader = LibraryLoader(igContext.fhirVersion)
            val adapter = LoggerAdapter(logger)
            val packages = npmProcessor.getPackageManager().npmList
            libraryManager.librarySourceLoader.registerProvider(
                NpmLibrarySourceProvider(packages, reader, adapter)
            )
            modelManager.modelInfoLoader.registerModelInfoProvider(
                NpmModelInfoProvider(packages, reader, adapter)
            )

            // TODO: This is a workaround for: a) multiple packages with the same package id will be
            // in the dependency list, and b) there are packages with different package ids but the
            // same base canonical (e.g. fhir.r4.examples has the same base canonical as fhir.r4)
            // NOTE: Using ensureNamespaceRegistered works around a but not b
            val keys = mutableSetOf<String?>()
            val uris = mutableSetOf<String?>()
            for (n in npmProcessor.namespaces) {
                if (!keys.contains(n.name) && !uris.contains(n.uri)) {
                    libraryManager.namespaceManager.addNamespace(n)
                    keys.add(n.name)
                    uris.add(n.uri)
                }
            }
        }
    }

    companion object {
        private val logger = LoggerFactory.getLogger(KnowledgeEnvironment::class.java)

        @JvmStatic fun builder(fhirVersion: FhirVersionEnum): Builder = Builder(fhirVersion)

        /** Resolves libraries, model info and value sets from [repository]. */
        @JvmStatic
        @JvmOverloads
        fun forRepository(
            repository: IRepository,
            settings: EvaluationSettings = EvaluationSettings.default,
        ): KnowledgeEnvironment =
            builder(repository.fhirContext().version.version)
                .settings(settings)
                .repository(repository)
                .build()
    }
}
