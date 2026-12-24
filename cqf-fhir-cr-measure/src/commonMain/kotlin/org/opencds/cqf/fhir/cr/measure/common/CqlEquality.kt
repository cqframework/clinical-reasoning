package org.opencds.cqf.fhir.cr.measure.common

import org.opencds.cqf.cql.engine.elm.executing.EqualEvaluator
import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.cql.engine.runtime.Value

/**
 * The key a value is stored under in [CqlValueSet], which decides what counts as the same item.
 *
 * Keying is what lets one relation answer every set operation. Comparing elements pairwise
 * instead - which is what these collections used to do - lets `add` and `contains` disagree,
 * because they reached for different notions of equality, and costs a linear scan per operation.
 */
internal sealed interface IdentityKey {

    /**
     * A FHIR resource, keyed by resource type and logical id. This is the case that matters: it
     * turns a deep structural walk of a resource graph into a string comparison.
     */
    private data class ResourceKey(val reference: String) : IdentityKey

    /**
     * A CQL value that is not a FHIR resource, or is one without an id, compared with CQL `=`.
     *
     * CQL `=` is not hash-compatible - `1.0 = 1.00` is true where the two have different structural
     * hashes, and DateTime comparison across precisions can be uncertain rather than false - so
     * there is no key to spread these across buckets. They all share one, which makes lookups among
     * them linear. There are few: resources take the keyed path above, and these are the `Date`s
     * and `Decimal`s a stratifier returns.
     */
    private class CqlValueKey(val value: Value) : IdentityKey {
        override fun hashCode(): Int = 0

        override fun equals(other: Any?): Boolean =
            this === other || (other is CqlValueKey && areEqual(value, other.value))
    }

    /** Anything else, such as the results of a function, on its own `equals`. */
    private data class PlainKey(val value: Any?) : IdentityKey

    companion object {
        fun of(value: Any?): IdentityKey {
            val reference = (value as? ClassInstance)?.takeIf { it.isAnyResource }?.reference
            return when {
                reference != null -> ResourceKey(reference)
                value is Value -> CqlValueKey(value)
                else -> PlainKey(value)
            }
        }

        private fun areEqual(a: Value, b: Value): Boolean =
            a === b || EqualEvaluator.equal(a, b)?.value == true
    }
}

/**
 * A Set that identifies FHIR resources by resource type and logical ID, so two instances describing
 * the same resource are one element. Values that are not resources keep CQL `=` semantics, and
 * everything else its own `equals`. The first of several equal elements is kept, and iteration is
 * in the order of insertion.
 */
open class CqlValueSet<T>() : AbstractMutableSet<T>() {

    private val elementsByKey = LinkedHashMap<IdentityKey, T>()

    constructor(elements: Iterable<T>) : this() {
        addAll(elements)
    }

    /** What decides about equality, for elements that wrap it. */
    protected open fun identityOf(element: Any?): Any? = element

    private fun keyFor(element: Any?): IdentityKey = IdentityKey.of(identityOf(element))

    override val size: Int
        get() = elementsByKey.size

    override fun iterator(): MutableIterator<T> = elementsByKey.values.iterator()

    override fun add(element: T): Boolean {
        val key = keyFor(element)
        if (elementsByKey.containsKey(key)) {
            return false
        }
        elementsByKey[key] = element
        return true
    }

    override fun contains(element: T): Boolean = containsValue(element)

    /** Whether the set has a value, which for wrapped elements doesn't have to be wrapped. */
    fun containsValue(value: Any?): Boolean = elementsByKey.containsKey(keyFor(value))

    override fun remove(element: T): Boolean {
        val key = keyFor(element)
        if (!elementsByKey.containsKey(key)) {
            return false
        }
        elementsByKey.remove(key)
        return true
    }

    /**
     * Retains the elements that `elements` has too.
     *
     * The inherited implementation would ask `elements` what it contains, and a plain list answers
     * that by object equality - which is how a population intersection silently drops resources.
     * Keying the other collection first means the comparison runs in this set's relation regardless
     * of what the other collection is.
     */
    override fun retainAll(elements: Collection<T>): Boolean =
        elementsByKey.keys.retainAll(elements.mapTo(HashSet()) { keyFor(it) })

    /** Overridden for the same reason as [retainAll]. */
    override fun removeAll(elements: Collection<T>): Boolean {
        var modified = false
        elements.forEach { modified = remove(it) || modified }
        return modified
    }

    override fun clear() = elementsByKey.clear()
}

/** A set of [CqlExpressionValue] that identifies elements by what they wrap. */
internal class CqlExpressionValueSet : CqlValueSet<CqlExpressionValue>() {
    override fun identityOf(element: Any?): Any? =
        if (element is CqlExpressionValue) element.raw else element
}
