package org.opencds.cqf.fhir.cr.measure.r4;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.hl7.fhir.r4.model.ResourceType;
import org.opencds.cqf.cql.engine.runtime.ClassInstance;
import org.opencds.cqf.fhir.cql.ClassInstanceHelper;
import org.opencds.cqf.fhir.cr.measure.common.PopulationBasisValidator;

/**
 * Validates group populations and stratifiers against population basis-es for R4.
 * Provides the types of R4; all validation logic lives in {@link PopulationBasisValidator} default
 * methods.
 */
public class R4PopulationBasisValidator implements PopulationBasisValidator {

    private static final Set<String> ALLOWED_STRATIFIER_VALUE_TYPES = Set.of(
            // What CQL calls it when it isn't in a list
            "FHIR.AdministrativeGender",
            "FHIR.CodeableConcept",
            "FHIR.Quantity",
            "FHIR.Range",
            "FHIR.Reference",
            "FHIR.Coding",
            "FHIR.Enumeration",
            // CQL type returned by some stratifier expression that don't map neatly to FHIR types
            "System.Code");

    private static final Set<String> RESOURCE_TYPES =
            Arrays.stream(ResourceType.values()).map(ResourceType::name).collect(Collectors.toUnmodifiableSet());

    private static final String MODEL_PACKAGE = "org.hl7.fhir.r4.model.";

    @Override
    public Set<String> allowedStratifierValueTypes() {
        return ALLOWED_STRATIFIER_VALUE_TYPES;
    }

    @Override
    public boolean isResourceType(String name) {
        return RESOURCE_TYPES.contains(name);
    }

    @Override
    public String typeOf(ClassInstance value) {
        // Converted because codes with a required binding are all enumerations in the model
        return "FHIR."
                + ClassInstanceHelper.convertToFhirR4(value)
                        .getClass()
                        .getName()
                        .substring(MODEL_PACKAGE.length());
    }
}
