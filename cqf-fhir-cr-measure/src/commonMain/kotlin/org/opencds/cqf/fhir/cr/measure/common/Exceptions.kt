package org.opencds.cqf.fhir.cr.measure.common

/**
 * The measure, or what was asked of it, isn't valid. It is the caller's to correct, so a server
 * reports it as a bad request.
 */
class MeasureValidationException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

/** Thrown when an expression that a measure uses has no result. */
class ExpressionResultNotFoundException(expressionType: String, expressionName: String?) :
    RuntimeException(
        "Expression result for type: '$expressionType' and expression name: '$expressionName' not found"
    )

/**
 * Thrown when a value extracted from a CQL `ExpressionResult` cannot be normalized by
 * [CqlExpressionValue] into the shape the caller expects (for example, when a Boolean criterion's
 * resolved subject-context lookup returns no result).
 */
class CqlExpressionValueException(message: String) : RuntimeException(message)

/**
 * Thrown when a Measure resource fails structural validation at MeasureDef build time — e.g. a
 * stratifier with no `criteria.expression` and no components, or other shape errors that make the
 * Measure un-evaluable.
 */
class InvalidMeasureDefinitionException(message: String) : RuntimeException(message)

/**
 * Thrown when a stratifier expression result type is not valid for stratification (e.g. a list of
 * FHIR resources instead of a scalar value).
 */
class InvalidStratifierExpressionTypeException(message: String) : RuntimeException(message)

/**
 * Thrown when a non-subject value stratifier component references a CQL expression that cannot be
 * resolved in the library.
 */
class StratifierExpressionNotFoundException(
    expression: String,
    measureUrl: String?,
    cause: Throwable,
) :
    RuntimeException(
        "Non-subject value stratifier component expression '$expression' could not be resolved for measure: $measureUrl",
        cause,
    )
