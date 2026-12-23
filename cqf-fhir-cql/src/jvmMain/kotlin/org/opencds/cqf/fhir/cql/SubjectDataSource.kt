package org.opencds.cqf.fhir.cql

import ca.uhn.fhir.repository.IRepository
import org.hl7.fhir.instance.model.api.IBaseBackboneElement
import org.hl7.fhir.instance.model.api.IBaseBundle
import org.opencds.cqf.cql.engine.data.DataProvider
import org.opencds.cqf.cql.engine.retrieve.RetrieveProvider
import org.opencds.cqf.cql.engine.terminology.TerminologyProvider
import org.opencds.cqf.fhir.cql.engine.retrieve.FederatedDataProvider
import org.opencds.cqf.fhir.cql.engine.retrieve.RepositoryRetrieveProvider
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveSettings
import org.opencds.cqf.fhir.utility.BundleHelper
import org.opencds.cqf.fhir.utility.model.FhirModelResolverCache
import org.opencds.cqf.fhir.utility.repository.InMemoryFhirRepository

/** Whose data is evaluated, such as `Patient` and `123`. */
data class Subject(val type: String, val id: String)

/** Supplies the data an engine retrieves from. */
fun interface SubjectDataSource {
    /**
     * @param subject whose data is needed, or null for an engine that is switched between subjects
     *   by changing its context
     */
    fun forSubject(subject: Subject?): DataProvider

    companion object {
        /** Every subject's data is in [repository], plus [additionalData] if given. */
        @JvmStatic
        @JvmOverloads
        fun forRepository(
            repository: IRepository,
            terminology: TerminologyProvider,
            settings: RetrieveSettings,
            additionalData: IBaseBundle? = null,
        ): SubjectDataSource {
            val repositories = mutableListOf(repository)
            if (
                additionalData != null &&
                    BundleHelper.getEntry<IBaseBackboneElement>(additionalData).isNotEmpty()
            ) {
                repositories.add(InMemoryFhirRepository(repository.fhirContext(), additionalData))
            }
            val modelResolver =
                FhirModelResolverCache.resolverForVersion(repository.fhirContext().version.version)
            return SubjectDataSource {
                val providers =
                    repositories.mapTo(mutableListOf<RetrieveProvider>()) {
                        RepositoryRetrieveProvider(it, terminology, settings)
                    }
                FederatedDataProvider(modelResolver, providers)
            }
        }
    }
}
