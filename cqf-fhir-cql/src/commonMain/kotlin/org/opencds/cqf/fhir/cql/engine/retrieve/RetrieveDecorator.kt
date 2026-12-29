package org.opencds.cqf.fhir.cql.engine.retrieve

import org.opencds.cqf.cql.engine.data.DataProvider

/**
 * Wraps the data provider of a new engine, for example to cache, time or trace its retrieves.
 * Called once per engine, so a decorator may return a provider that holds per-engine state.
 */
fun interface RetrieveDecorator {
    fun decorate(inner: DataProvider): DataProvider
}
