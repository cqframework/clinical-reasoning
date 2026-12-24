package org.opencds.cqf.fhir.cr.measure.common;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.io.Serializable;

/**
 * How a measure defines an expression whose result explains why a subject is in a population
 */
public final class SupportingEvidenceDef implements Serializable {
    private final String expression;
    private final String systemUrl;
    private final String name;

    @Nullable
    private final String expressionDescription;

    @Nullable
    private final String expressionLanguage;

    @Nullable
    private final ConceptDef code;

    /**
     * @param expression CQL expression name found in the library where the expression resides.
     * @param systemUrl the url that will be used on MeasureReport to signify results as 'Supporting Evidence'
     * @param expressionDescription the text describing any context as to how the result is supporting evidence
     * @param name the unique identifier for the supporting evidence component
     * @param expressionLanguage language tag for expression ex: 'text/cql-identifier'
     * @param code CodeableConcept for expression definition
     */
    public SupportingEvidenceDef(
            String expression,
            String systemUrl,
            @Nullable String expressionDescription,
            String name,
            @Nullable String expressionLanguage,
            @Nullable ConceptDef code) {
        // must be populated
        this.expression = requireNonBlank(expression, "expression");
        this.systemUrl = requireNonBlank(systemUrl, "systemUrl");
        this.name = requireNonBlank(name, "name");
        // optionally populated
        this.expressionDescription = expressionDescription;
        this.expressionLanguage = expressionLanguage;
        this.code = code;
    }

    public String getSystemUrl() {
        return this.systemUrl;
    }

    public String getExpression() {
        return this.expression;
    }

    @Nullable
    public String getExpressionDescription() {
        return this.expressionDescription;
    }

    public String getName() {
        return this.name;
    }

    @Nullable
    public String getExpressionLanguage() {
        return this.expressionLanguage;
    }

    @Nullable
    public ConceptDef getCode() {
        return this.code;
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null) {
            throw new InvalidRequestException(fieldName + " must not be null");
        }
        if (value.isBlank()) {
            throw new InvalidRequestException(fieldName + " must not be blank");
        }
        return value;
    }
}
