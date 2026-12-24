package org.opencds.cqf.fhir.cr.measure.pipeline;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.hl7.fhir.instance.model.api.IBase;
import org.hl7.fhir.instance.model.api.IBaseCoding;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IPrimitiveType;
import org.opencds.cqf.cql.engine.runtime.ClassInstance;
import org.opencds.cqf.cql.engine.runtime.Code;
import org.opencds.cqf.fhir.cql.ClassInstanceHelper;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cql.engine.parameters.CqlFhirParametersConverter;
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue;
import org.opencds.cqf.fhir.cr.measure.common.FhirModel;
import org.opencds.cqf.fhir.cr.measure.common.ResultTypes;
import org.opencds.cqf.fhir.utility.adapter.IAdapterFactory;

/**
 * Reduces CQL results to the keys and text that rows hold, for whichever FHIR version it is given.
 * After this nothing in the pipeline depends on the version, until a report is rendered.
 */
final class FhirValues {

    private static final String NULL_VALUE = "null";
    private static final String EMPTY_VALUE = "empty";
    private static final int MAX_LISTED_VALUES = 5;

    private final FhirModel model;
    private final ResultTypes types;
    private final FhirContext fhirContext;
    private final CqlFhirParametersConverter converter;
    private final IAdapterFactory adapters;

    FhirValues(FhirModel model) {
        this.model = model;
        this.types = new ResultTypes(model);
        this.fhirContext = model.context();
        this.converter = Engines.getCqlFhirParametersConverter(fhirContext);
        this.adapters = IAdapterFactory.forFhirContext(fhirContext);
    }

    FhirModel model() {
        return model;
    }

    /** What types the values can have. */
    ResultTypes types() {
        return types;
    }

    FhirVersionEnum version() {
        return fhirContext.getVersion().getVersion();
    }

    /**
     * A value as strata and supplemental data show it.
     *
     * @param key the same for values that count as equal
     * @param resource set when the value is a resource
     */
    record Described(String key, String text, @Nullable IBaseResource resource) {}

    Described describe(@Nullable Object cqlValue) {
        var value = toPlainValue(cqlValue);
        return new Described(key(value), text(value), value instanceof IBaseResource resource ? resource : null);
    }

    /**
     * What an item of a population is counted by: the reference of a resource, and otherwise the
     * value as text.
     */
    @Nullable
    String itemKey(@Nullable Object item) {
        if (item == null) {
            return null;
        }
        if (item instanceof IBaseResource resource && !resource.getIdElement().isEmpty()) {
            return reference(resource);
        }
        if (item instanceof ClassInstance instance) {
            var reference = ClassInstanceHelper.getId(instance);
            if (reference != null) {
                return reference;
            }
        }
        return item.toString();
    }

    /** Whether {@link #itemKey} of the value identifies it wherever it occurs. */
    boolean hasId(@Nullable Object value) {
        return value instanceof IBaseResource resource
                        && !resource.getIdElement().isEmpty()
                || value instanceof ClassInstance instance && ClassInstanceHelper.getId(instance) != null;
    }

    boolean isResource(@Nullable Object value) {
        return value instanceof IBaseResource
                || value instanceof ClassInstance instance && ClassInstanceHelper.isFhirResource(version(), instance);
    }

    /** Not every conversion from CQL puts the type in the id. */
    @Nullable
    private static String reference(IBaseResource resource) {
        var id = resource.getIdElement();
        return id.hasIdPart() && !id.hasResourceType()
                ? resource.fhirType() + "/" + id.getIdPart()
                : id.toVersionless().getValue();
    }

    String toJson(IBaseResource resource) {
        return fhirContext.newJsonParser().encodeResourceToString(resource);
    }

    /** CQL's own text form of a value adds formatting, such as the quotes around a string. */
    @Nullable
    private Object toPlainValue(@Nullable Object value) {
        if (value instanceof org.opencds.cqf.cql.engine.runtime.String string) {
            return string.getValue();
        }
        if (value instanceof org.opencds.cqf.cql.engine.runtime.Boolean bool) {
            return bool.getValue();
        }
        if (value instanceof org.opencds.cqf.cql.engine.runtime.Integer integer) {
            return integer.getValue();
        }
        if (value instanceof org.opencds.cqf.cql.engine.runtime.Long number) {
            return number.getValue();
        }
        if (value instanceof org.opencds.cqf.cql.engine.runtime.Decimal decimal) {
            return decimal.getValue();
        }
        return converter.convertToFhirIfNeeded(value);
    }

    private String key(@Nullable Object value) {
        var blank = nullOrEmpty(value);
        if (blank != null) {
            return blank;
        }
        String key;
        if (value instanceof IBaseCoding coding) {
            // ASSUMPTION: a stratifier or supplemental data element doesn't have different systems with
            // the same code
            key = "coding-" + coding.getCode();
        } else if (isType(value, "CodeableConcept")) {
            key = "codeable-concept-" + codeOfConcept(value);
        } else if (value instanceof Code code) {
            key = "code-" + code.getCode();
        } else if (value instanceof Enum<?>) {
            key = "enum-" + value;
        } else if (value instanceof IPrimitiveType<?> primitive) {
            key = "primitive-" + primitive.getValueAsString();
        } else {
            key = isScalar(value) ? scalarText(value) : value.toString();
        }
        if (key == null) {
            // Not the value itself, whose text can be different each time
            var type = value instanceof IBase element
                    ? element.fhirType()
                    : value.getClass().getSimpleName();
            throw new InvalidRequestException("found a null key for a value of type: %s".formatted(type));
        }
        return key;
    }

    private String text(@Nullable Object value) {
        var blank = nullOrEmpty(value);
        if (blank != null) {
            return blank;
        }
        if (isScalar(value)) {
            return scalarText(value);
        }
        if (value instanceof Iterable<?> values) {
            return StreamSupport.stream(values.spliterator(), false)
                    .limit(MAX_LISTED_VALUES)
                    .map(element -> text(toPlainValue(element)))
                    .collect(Collectors.joining(","));
        }
        return value.toString();
    }

    private static boolean isScalar(Object value) {
        return value instanceof IBase || value instanceof Code;
    }

    private String scalarText(Object value) {
        if (value instanceof IBaseCoding coding) {
            return coding.getCode();
        }
        if (value instanceof Code code) {
            return code.getCode();
        }
        if (value instanceof IPrimitiveType<?> primitive) {
            return primitive.getValueAsString();
        }
        if (value instanceof IBaseResource resource) {
            return reference(resource);
        }
        if (isType(value, "CodeableConcept")) {
            return codeOfConcept(value);
        }
        if (isType(value, "Identifier")) {
            return adapters.createIdentifier((IBase) value).getValue();
        }
        return value.toString();
    }

    private String codeOfConcept(Object concept) {
        return adapters.createCodeableConcept((IBase) concept)
                .getCodingFirstRep()
                .getCode();
    }

    private static boolean isType(Object value, String fhirType) {
        return value instanceof IBase base && fhirType.equals(base.fhirType());
    }

    /** Subjects with a null, or an empty list, are in a stratum of their own. */
    @Nullable
    private static String nullOrEmpty(@Nullable Object value) {
        if (value == null) {
            return NULL_VALUE;
        }
        return CqlExpressionValue.ofRaw(null, value, null).isEmpty() ? EMPTY_VALUE : null;
    }
}
