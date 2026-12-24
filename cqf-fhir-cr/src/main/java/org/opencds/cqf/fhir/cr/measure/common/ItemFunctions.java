package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;

/**
 * The functions of a measure's library, for the subject that is being evaluated. Their bodies can
 * retrieve the subject's data, so they can only be called during its turn.
 */
public interface ItemFunctions {

    /** Whether the name is that of a function, and not of an expression with one value for the subject. */
    boolean isFunction(String expression);

    /**
     * @param item what to call the function with, or null to call it without an argument
     * @return what the function returned, with the resources that it read
     */
    CqlExpressionValue call(String function, @Nullable Object item);
}
