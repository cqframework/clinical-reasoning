package org.opencds.cqf.fhir.cr.measure.common;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.hl7.cql.model.ChoiceType;
import org.hl7.cql.model.ClassType;
import org.hl7.cql.model.DataType;
import org.hl7.cql.model.IntervalType;
import org.hl7.cql.model.ListType;
import org.hl7.cql.model.NamedType;
import org.hl7.fhir.instance.model.api.IBase;
import org.opencds.cqf.cql.engine.runtime.ClassInstance;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.cql.engine.runtime.Value;
import org.opencds.cqf.fhir.cr.measure.MeasureStratifierType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The types that CQL can return for what a measure uses it as. A population consists of its group's
 * population basis, as does a criteria stratifier, and any other stratifier has scalar values.
 * <p>
 * CQL declares what an expression returns, so {@link MeasureChecks} finds most mistakes before any
 * subject is evaluated. It only rejects what can never be right. A choice, or a type that others
 * derive from, is only decided by the results.
 */
public final class ResultTypes {

    private static final Logger logger = LoggerFactory.getLogger(ResultTypes.class);

    private static final String FHIR = "FHIR.";
    private static final String SYSTEM = "System.";
    private static final String BOOLEAN = SYSTEM + "Boolean";
    private static final String STRING = SYSTEM + "String";

    private static final Set<String> SCALARS = Set.of(
            BOOLEAN,
            STRING,
            SYSTEM + "Integer",
            SYSTEM + "Long",
            SYSTEM + "Decimal",
            SYSTEM + "Code",
            FHIR + "CodeableConcept",
            FHIR + "Coding",
            FHIR + "Quantity",
            FHIR + "Range",
            FHIR + "Reference");

    private static final Set<String> PRIMITIVE_ELEMENTS = Set.of("id", "extension", "value");

    private final FhirModel model;

    public ResultTypes(FhirModel model) {
        this.model = model;
    }

    // What CQL declares

    void checkDeclaredItems(String url, GroupDef group, PopulationDef population, DataType declared) {
        var item = itemType(group);
        if (model.hasPopulationBasis() && item != null && cannotBe(item, declared, false)) {
            throw wrongItems(url, group, population, names(declared), List.of());
        }
    }

    void checkDeclaredCriteria(String url, GroupDef group, StratifierDef stratifier, DataType declared) {
        var item = basisOf(group).equals("string") ? STRING : itemType(group);
        if (model.hasPopulationBasis() && item != null && cannotBe(item, declared, false)) {
            throw wrongCriteria(url, group, stratifier, names(declared));
        }
    }

    void checkDeclaredValue(
            String url, GroupDef group, StratifierDef stratifier, StratifierComponentDef component, DataType declared) {
        if (model.hasPopulationBasis() && isResource(declared)) {
            throw wrongValue(url, group, stratifier, component, names(declared));
        }
    }

    /** Whether no value of the declared type passes {@link #checkItems}. */
    private boolean cannotBe(String item, DataType declared, boolean inList) {
        if (declared instanceof ListType list) {
            return inList || cannotBe(item, list.getElementType(), true);
        }
        if (declared instanceof ChoiceType choice) {
            return choice.getTypes().stream().allMatch(type -> cannotBe(item, type, inList));
        }
        if (!(declared instanceof NamedType named)) {
            return inList;
        }
        var name = named.getName();
        if (name.equals(item) || name.equals(SYSTEM + "Any")) {
            return false;
        }
        if (name.startsWith(SYSTEM)) {
            return inList || name.equals(BOOLEAN);
        }
        // Types of other models are profiles, whose values are resources
        return item.equals(BOOLEAN) || isResource(declared);
    }

    private boolean isResource(DataType declared) {
        if (declared instanceof ListType list) {
            return isResource(list.getElementType());
        }
        if (declared instanceof ChoiceType choice) {
            return choice.getTypes().stream().allMatch(this::isResource);
        }
        return declared instanceof ClassType type
                && type.getName().startsWith(FHIR)
                && model.isResourceType(type.getSimpleName());
    }

    private static List<String> names(DataType declared) {
        if (declared instanceof ListType list) {
            return names(list.getElementType());
        }
        if (declared instanceof ChoiceType choice) {
            return choice.getTypes().stream()
                    .flatMap(type -> names(type).stream())
                    .toList();
        }
        if (declared instanceof IntervalType) {
            return List.of("Interval");
        }
        return List.of(declared instanceof NamedType named ? named.getName() : "Tuple");
    }

    // What CQL returned

    /** @param result of the population's criteria */
    public void checkItems(
            @Nullable String url, GroupDef group, PopulationDef population, @Nullable CqlExpressionValue result) {
        var item = itemType(group);
        if (!model.hasPopulationBasis() || item == null) {
            return;
        }
        var types = values(result).map(ResultTypes::typeOf).toList();
        var matching = types.stream().filter(item::equals).toList();
        if (matching.size() != types.size()) {
            throw wrongItems(url, group, population, types, matching);
        }
    }

    public void checkCriteria(
            @Nullable String url, GroupDef group, StratifierDef stratifier, @Nullable CqlExpressionValue result) {
        if (!model.hasPopulationBasis()) {
            return;
        }
        var types = values(result).map(ResultTypes::typeOf).toList();
        if (types.isEmpty()) {
            logger.debug("Criteria-based stratifier results are empty for measure: {}", url);
        } else if (types.stream().noneMatch(matchesBasis(basisOf(group)))) {
            throw wrongCriteria(url, group, stratifier, types);
        }
    }

    public void checkValue(
            @Nullable String url,
            GroupDef group,
            StratifierDef stratifier,
            StratifierComponentDef component,
            @Nullable CqlExpressionValue result) {
        if (!model.hasPopulationBasis()) {
            return;
        }
        var invalid = values(result)
                .filter(value -> !isScalar(value))
                .map(ResultTypes::typeOf)
                .toList();
        if (!invalid.isEmpty()) {
            throw wrongValue(url, group, stratifier, component, invalid);
        }
    }

    /** The values whose type matters. Any single value that is not of FHIR or a boolean is taken as it is. */
    private static Stream<Object> values(@Nullable CqlExpressionValue result) {
        if (result == null) {
            return Stream.of();
        }
        return result.isIterable()
                        || result.raw() instanceof ClassInstance
                        || result.raw() instanceof org.opencds.cqf.cql.engine.runtime.Boolean
                ? result.nonNullValues().stream()
                : Stream.of();
    }

    private static String typeOf(Object value) {
        if (value instanceof ClassInstance instance) {
            return FHIR + instance.getType().getLocalPart();
        }
        if (value instanceof IBase element) {
            return FHIR + element.fhirType();
        }
        if (value instanceof Interval) {
            return SYSTEM + "Interval";
        }
        return SYSTEM
                + (value instanceof Value cql
                        ? cql.getTypeAsString()
                        : value.getClass().getSimpleName());
    }

    private static boolean isScalar(Object value) {
        return SCALARS.contains(typeOf(value)) || value instanceof ClassInstance instance && isPrimitive(instance);
    }

    /**
     * A code, a date and so on. The names of primitive types start in lower case, except those that the
     * model gives to codes with a fixed set of values, such as AdministrativeGender.
     */
    private static boolean isPrimitive(ClassInstance value) {
        return Character.isLowerCase(value.getType().getLocalPart().charAt(0))
                || value.has("value")
                        && !(value.get("value") instanceof ClassInstance)
                        && PRIMITIVE_ELEMENTS.containsAll(value.getElements().keySet());
    }

    // What a measure asks for

    private static String basisOf(GroupDef group) {
        return String.valueOf(group.getPopulationBasis().code());
    }

    /** What populations consist of, or null if that is not checked, such as for dates. */
    @Nullable
    private String itemType(GroupDef group) {
        if (group.isBooleanBasis()) {
            return BOOLEAN;
        }
        return model.isResourceType(basisOf(group)) ? FHIR + basisOf(group) : null;
    }

    /** FHIR's codes for primitive types are in lower case, unlike the names of CQL's types. */
    private static Predicate<String> matchesBasis(String basis) {
        return type -> switch (type) {
            case BOOLEAN -> basis.equals("boolean");
            case STRING -> basis.equals("string");
            default -> basis.equals(simpleName(type));
        };
    }

    private static String simpleName(String type) {
        return type.substring(type.lastIndexOf('.') + 1);
    }

    private static List<String> simpleNames(List<String> types) {
        return types.stream().map(ResultTypes::simpleName).distinct().toList();
    }

    private static RuntimeException wrongItems(
            @Nullable String url,
            GroupDef group,
            PopulationDef population,
            List<String> types,
            List<String> matchingTypes) {
        return new InvalidRequestException(
                "group expression criteria results for expression: [%s] and scoring: [%s] must fall within accepted types for population basis: [%s] for Measure: [%s] due to mismatch between total result classes: %s and matching result classes: %s"
                        .formatted(
                                population.expression(),
                                group.measureScoring(),
                                basisOf(group),
                                url,
                                simpleNames(types),
                                simpleNames(matchingTypes)));
    }

    private static RuntimeException wrongCriteria(
            @Nullable String url, GroupDef group, StratifierDef stratifier, List<String> types) {
        return new InvalidRequestException(
                "criteria-based stratifier is invalid for expression: [%s] due to mismatch between population basis: [%s] and result types: %s for measure URL: %s"
                        .formatted(stratifier.expression(), basisOf(group), simpleNames(types), url));
    }

    private static RuntimeException wrongValue(
            @Nullable String url,
            GroupDef group,
            StratifierDef stratifier,
            StratifierComponentDef component,
            List<String> types) {
        return new InvalidStratifierExpressionTypeException(
                stratifier.getStratifierType() == MeasureStratifierType.NON_SUBJECT_VALUE
                        ? "non-subject value stratifier is invalid for expression: [%s] with result types: %s for population basis: [%s] for measure URL: %s. Expected a scalar or scalar-returning function"
                                .formatted(component.expression(), simpleNames(types), basisOf(group), url)
                        : "value stratifier is invalid for expression: [%s] with result types: %s for measure URL: %s. Expected a scalar type"
                                .formatted(component.expression(), simpleNames(types), url));
    }
}
