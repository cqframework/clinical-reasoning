package org.opencds.cqf.fhir.cr.measure.common

/** A copy that can't be changed, not even from Java, where every Kotlin list has mutators. */
internal fun <T> List<T>.immutableCopy(): List<T> = buildList(size) { addAll(this@immutableCopy) }

/** The same for a map, with each of its values converted. */
internal fun <K, V, R> Map<K, V>.immutableCopy(convert: (V) -> R): Map<K, R> =
    buildMap(size) {
        for ((key, value) in this@immutableCopy) {
            put(key, convert(value))
        }
    }
