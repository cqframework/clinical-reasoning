package org.opencds.cqf.fhir.utility.repository

import org.opencds.cqf.fhir.context.FhirContext
import org.opencds.cqf.fhir.instance.model.api.IBaseResource
import org.opencds.cqf.fhir.repository.IRepository
import org.opencds.cqf.fhir.utility.matcher.ResourceMatcher

expect object Repositories {
    fun createRestRepository(fhirContext: FhirContext, endpoint: IBaseResource?): IRepository?

    fun proxy(
        localRepository: IRepository,
        useLocalData: Boolean?,
        dataEndpoint: IBaseResource?,
        contentEndpoint: IBaseResource?,
        terminologyEndpoint: IBaseResource?,
    ): IRepository?

    fun proxy(
        localRepository: IRepository,
        useServerData: Boolean?,
        dataRepository: IRepository?,
        contentRepository: IRepository?,
        terminologyRepository: IRepository?,
    ): IRepository?

    fun getResourceMatcher(context: FhirContext): ResourceMatcher
}
