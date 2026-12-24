package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.StreamSupport;
import org.opencds.cqf.cql.engine.execution.ExpressionResult;
import org.opencds.cqf.cql.engine.runtime.Value;

/**
 * Wrapper around the raw {@code Value} returned by
 * {@link ExpressionResult#getValue()}.
 * <p>
 * Centralizes the null / Boolean / Iterable / scalar normalization that was previously
 * scattered across measure-evaluation call sites, so the contract between the CQL engine
 * and the measure pipeline is testable in one place.
 */
public final class CqlExpressionValue {

    private static final CqlExpressionValue EMPTY = new CqlExpressionValue(null, null, Collections.emptySet());

    private final @Nullable String expressionName;
    private final @Nullable Object raw;
    private final Set<Value> evaluatedResources;

    private CqlExpressionValue(@Nullable String expressionName, @Nullable Object raw, Set<Value> evaluatedResources) {
        this.expressionName = expressionName;
        this.raw = raw;
        this.evaluatedResources = evaluatedResources;
    }

    /**
     * Wraps an {@link ExpressionResult}. Accepts a null result and yields an empty wrapper.
     */
    public static CqlExpressionValue of(@Nullable String expressionName, @Nullable ExpressionResult result) {
        if (result == null) {
            return EMPTY;
        }
        var resources = result.getEvaluatedResources();
        return new CqlExpressionValue(
                expressionName, result.getValue(), resources != null ? resources : Collections.emptySet());
    }

    /**
     * Wraps a raw value plus its evaluated-resource set directly. Useful for tests and
     * for callers that already hold the underlying value.
     */
    public static CqlExpressionValue ofRaw(
            @Nullable String expressionName, @Nullable Object value, @Nullable Set<Value> evaluatedResources) {
        if (value instanceof ExpressionResult expressionResult) {
            return of(expressionName, expressionResult);
        }
        return new CqlExpressionValue(
                expressionName, value, evaluatedResources != null ? evaluatedResources : Collections.emptySet());
    }

    /**
     * Returns a wrapper whose value is null and whose evaluated-resources set is empty.
     */
    public static CqlExpressionValue empty() {
        return EMPTY;
    }

    @Nullable
    public String expressionName() {
        return expressionName;
    }

    public boolean isNull() {
        return raw == null;
    }

    public boolean isBoolean() {
        return raw instanceof Boolean || raw instanceof org.opencds.cqf.cql.engine.runtime.Boolean;
    }

    public boolean isTrue() {
        if (raw instanceof Boolean bool) {
            return bool;
        }
        if (raw instanceof org.opencds.cqf.cql.engine.runtime.Boolean cqlBool) {
            return cqlBool.getValue();
        }
        return false;
    }

    public boolean isIterable() {
        return raw instanceof Iterable<?>;
    }

    public boolean isMap() {
        return raw instanceof Map<?, ?>;
    }

    /**
     * True when the underlying value is null, an empty {@link Iterable} (or {@link Collection}),
     * or an empty {@link Map}.
     */
    public boolean isEmpty() {
        if (raw == null) {
            return true;
        }
        if (raw instanceof Collection<?> collection) {
            return collection.isEmpty();
        }
        if (raw instanceof Map<?, ?> map) {
            return map.isEmpty();
        }
        if (raw instanceof org.opencds.cqf.cql.engine.runtime.List list) {
            return !list.iterator().hasNext();
        }
        return false;
    }

    public Optional<Boolean> asBoolean() {
        return raw instanceof org.opencds.cqf.cql.engine.runtime.Boolean b
                ? Optional.of(b.getValue())
                : Optional.empty();
    }

    /**
     * Returns the underlying value as a typed {@link Map} when it is one, otherwise empty.
     * The single unchecked cast is localized here so call sites do not have to repeat it.
     * Used for arbitrary CQL Map values (e.g. supporting evidence, formatting).
     */
    @SuppressWarnings("unchecked")
    public Optional<Map<Object, Object>> asMap() {
        return raw instanceof Map<?, ?> map ? Optional.of((Map<Object, Object>) map) : Optional.empty();
    }

    /**
     * Normalizes the value to an {@link Iterable}: null becomes an empty list, an existing
     * iterable is returned as-is, and a scalar is wrapped in a single-element list.
     */
    @SuppressWarnings("unchecked")
    public Iterable<Object> asIterable() {
        if (raw == null) {
            return Collections.emptyList();
        }
        if (raw instanceof Iterable<?> iterable) {
            return (Iterable<Object>) iterable;
        }
        return Collections.singletonList(raw);
    }

    /**
     * Like {@link #asIterable()} but preserves a true-null result rather than coercing to
     * an empty list. Mirrors the legacy {@code evaluateSupportingCriteria} contract where
     * a null indicates "no result evaluated" and is meaningful to downstream consumers.
     */
    @SuppressWarnings("unchecked")
    public @Nullable Iterable<Object> asIterableOrNull() {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Iterable<?> iterable) {
            return (Iterable<Object>) iterable;
        }
        return Collections.singletonList(raw);
    }

    /**
     * Returns the underlying value(s) as a {@link Set} that uses FHIR-resource and CQL-type
     * identity semantics: scalars are wrapped in a single-element set, iterables are flattened
     * into the set, and a null value yields an empty set.
     */
    @SuppressWarnings("unchecked")
    public Set<Object> valueAsSet() {
        if (raw == null) {
            return new HashSetForFhirResourcesAndCqlTypes<>();
        }
        if (raw instanceof Iterable<?> iterable) {
            return new HashSetForFhirResourcesAndCqlTypes<>((Iterable<Object>) iterable);
        }
        return new HashSetForFhirResourcesAndCqlTypes<>(raw);
    }

    /**
     * Returns the underlying value(s) as a {@link List} with nulls filtered out. A scalar
     * becomes a single-element list, an iterable is flattened (preserving order, dropping
     * nulls), and a null value yields an empty list.
     */
    public List<Object> nonNullValues() {
        if (raw == null) {
            return Collections.emptyList();
        }
        if (raw instanceof Iterable<?> iterable) {
            return StreamSupport.stream(iterable.spliterator(), false)
                    .filter(Objects::nonNull)
                    .collect(ArrayList::new, ArrayList::add, ArrayList::addAll);
        }
        return List.of(raw);
    }

    public Set<Value> evaluatedResources() {
        return evaluatedResources;
    }

    public @Nullable Object raw() {
        return raw;
    }
}
