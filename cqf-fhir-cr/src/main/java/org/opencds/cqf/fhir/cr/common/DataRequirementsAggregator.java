package org.opencds.cqf.fhir.cr.common;

import static java.util.Objects.requireNonNull;

import ca.uhn.fhir.context.BaseRuntimeChildDefinition;
import ca.uhn.fhir.context.BaseRuntimeElementCompositeDefinition;
import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.util.FhirTerser;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import org.hl7.fhir.instance.model.api.IBase;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.opencds.cqf.fhir.utility.adapter.IAdapterFactory;

/**
 * Combines the module-definition Libraries that {@code $data-requirements} returns for several
 * artifacts into one, as the CRMI 3.0.0 operation specifies: "When multiple artifacts are specified,
 * the result is the aggregate data requirements for all the artifacts."
 *
 * <p>A single Library is returned as it is, so a request for one artifact gives the same result as
 * before multi-artifact support. For several, the result has:
 *
 * <ul>
 *   <li>every distinct data requirement, parameter and extension of the inputs, in input order;
 *   <li>one related artifact per type and resource, in input order. When several inputs name the
 *       same dependency, the first one is kept and the extensions of the others (for example CRMI
 *       dependency roles) are added to it, without duplicates;
 *   <li>the inputs' status when they all agree, and {@code unknown} otherwise.
 * </ul>
 *
 * <p>The inputs are not changed: the result holds copies of their elements.
 */
public final class DataRequirementsAggregator {
    static final String NAME = "EffectiveDataRequirements";
    static final String MIXED_STATUS = "unknown";

    private DataRequirementsAggregator() {}

    public static IBaseResource aggregate(FhirContext fhirContext, List<? extends IBaseResource> libraries) {
        requireNonNull(fhirContext, "fhirContext");
        requireNonNull(libraries, "libraries");
        if (libraries.isEmpty()) {
            throw new IllegalArgumentException("At least one Library is required");
        }
        if (libraries.size() == 1) {
            return libraries.get(0);
        }

        var definition = fhirContext.getResourceDefinition("Library");
        var result = definition.newInstance();
        var factory = IAdapterFactory.forFhirContext(fhirContext);
        var adapter = factory.createLibrary(result);
        adapter.setName(NAME);
        adapter.setType("module-definition");
        adapter.setStatus(status(factory, libraries));

        var terser = fhirContext.newTerser();
        for (var child : List.of("extension", "parameter", "dataRequirement")) {
            appendDistinct(definition.getChildByName(child), libraries, result);
        }
        appendRelatedArtifacts(fhirContext, terser, definition.getChildByName("relatedArtifact"), libraries, result);
        return result;
    }

    private static String status(IAdapterFactory factory, List<? extends IBaseResource> libraries) {
        var first = factory.createLibrary(libraries.get(0)).getStatus();
        for (var library : libraries) {
            if (!Objects.equals(first, factory.createLibrary(library).getStatus())) {
                return MIXED_STATUS;
            }
        }
        return first;
    }

    private static void appendDistinct(
            BaseRuntimeChildDefinition child, List<? extends IBaseResource> libraries, IBaseResource result) {
        var added = new ArrayList<IBase>();
        for (var library : libraries) {
            for (var value : child.getAccessor().getValues(library)) {
                if (added.stream().noneMatch(a -> deepEquals(a, value))) {
                    var copy = copy(value);
                    added.add(copy);
                    child.getMutator().addValue(result, copy);
                }
            }
        }
    }

    private static void appendRelatedArtifacts(
            FhirContext fhirContext,
            FhirTerser terser,
            BaseRuntimeChildDefinition child,
            List<? extends IBaseResource> libraries,
            IBaseResource result) {
        var added = new ArrayList<IBase>();
        var byKey = new HashMap<String, IBase>();
        for (var library : libraries) {
            for (var value : child.getAccessor().getValues(library)) {
                var key = key(fhirContext, terser, value);
                var existing = key == null ? null : byKey.get(key);
                if (existing != null) {
                    mergeExtensions(fhirContext, value, existing);
                } else if (key != null || added.stream().noneMatch(a -> deepEquals(a, value))) {
                    var copy = copy(value);
                    added.add(copy);
                    if (key != null) {
                        byKey.put(key, copy);
                    }
                    child.getMutator().addValue(result, copy);
                }
            }
        }
    }

    /** The type and target resource of a related artifact, or null when it has no resource. */
    private static String key(FhirContext fhirContext, FhirTerser terser, IBase relatedArtifact) {
        // DSTU3 relatedArtifact.resource is a Reference; later versions use a canonical
        var resourcePath =
                fhirContext.getVersion().getVersion() == FhirVersionEnum.DSTU3 ? "resource.reference" : "resource";
        var resource = terser.getSinglePrimitiveValueOrNull(relatedArtifact, resourcePath);
        if (resource == null) {
            return null;
        }
        return terser.getSinglePrimitiveValueOrNull(relatedArtifact, "type") + " " + resource;
    }

    private static void mergeExtensions(FhirContext fhirContext, IBase from, IBase into) {
        var definition = (BaseRuntimeElementCompositeDefinition<?>) fhirContext.getElementDefinition(into.getClass());
        var extension = definition.getChildByName("extension");
        var present = new ArrayList<>(extension.getAccessor().getValues(into));
        for (var value : extension.getAccessor().getValues(from)) {
            if (present.stream().noneMatch(p -> deepEquals(p, value))) {
                var copy = copy(value);
                present.add(copy);
                extension.getMutator().addValue(into, copy);
            }
        }
    }

    private static boolean deepEquals(IBase a, IBase b) {
        if (a instanceof org.hl7.fhir.r4.model.Base x && b instanceof org.hl7.fhir.r4.model.Base y) {
            return x.equalsDeep(y);
        }
        if (a instanceof org.hl7.fhir.r5.model.Base x && b instanceof org.hl7.fhir.r5.model.Base y) {
            return x.equalsDeep(y);
        }
        if (a instanceof org.hl7.fhir.dstu3.model.Base x && b instanceof org.hl7.fhir.dstu3.model.Base y) {
            return x.equalsDeep(y);
        }
        return Objects.equals(a, b);
    }

    private static IBase copy(IBase value) {
        if (value instanceof org.hl7.fhir.r4.model.Base b) {
            return b.copy();
        }
        if (value instanceof org.hl7.fhir.r5.model.Base b) {
            return b.copy();
        }
        // DSTU3 declares copy() on Element rather than Base
        if (value instanceof org.hl7.fhir.dstu3.model.Element e) {
            return e.copy();
        }
        throw new IllegalArgumentException(
                "Unsupported element type: " + value.getClass().getName());
    }
}
