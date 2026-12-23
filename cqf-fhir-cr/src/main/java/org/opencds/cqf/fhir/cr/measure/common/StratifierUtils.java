package org.opencds.cqf.fhir.cr.measure.common;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.opencds.cqf.cql.engine.runtime.ClassInstance;
import org.opencds.cqf.fhir.cql.ClassInstanceHelper;

/**
 * Various FHIR version-agnostic utilities for working with Stratifiers.
 */
public class StratifierUtils {

    private StratifierUtils() {
        // Static utility class
    }

    /** @param elementType names the class of a FHIR value in a list */
    static List<String> extractClassesFromSingleOrListResult(
            CqlExpressionValue value, Function<ClassInstance, String> elementType) {
        if (value.isNull()) {
            return Collections.emptyList();
        }

        Object raw = value.raw();
        if (raw instanceof Class<?> clazz) {
            return List.of(clazz.getName());
        }

        if (!value.isIterable()) {
            if (raw instanceof ClassInstance classInstance) {
                return List.of(ClassInstanceHelper.getClassName(classInstance));
            } else if (raw instanceof org.opencds.cqf.cql.engine.runtime.Boolean) {
                return List.of(org.opencds.cqf.cql.engine.runtime.Boolean.class.getName());
            }
            return Collections.emptyList();
        }

        return getStream(value.asIterable())
                .filter(Objects::nonNull)
                .map(element -> element instanceof ClassInstance classInstance
                        ? elementType.apply(classInstance)
                        : element.getClass().getName())
                .toList();
    }

    private static Stream<?> getStream(Iterable<?> iterable) {
        if (iterable instanceof List<?> list) {
            return list.stream();
        }

        // It's entirely possible CQL returns an Iterable that is not a List, so we need to handle that case
        return StreamSupport.stream(iterable.spliterator(), false);
    }
}
