package org.opencds.cqf.fhir.cr.measure.common

/**
 * How a measure defines an expression whose result explains why a subject is in a population
 *
 * @param expression CQL expression name found in the library where the expression resides.
 * @param systemUrl the url that will be used on MeasureReport to signify results as 'Supporting
 *   Evidence'
 * @param expressionDescription the text describing any context as to how the result is supporting
 *   evidence
 * @param name the unique identifier for the supporting evidence component
 * @param expressionLanguage language tag for expression ex: 'text/cql-identifier'
 * @param code CodeableConcept for expression definition
 */
class SupportingEvidenceDef(
    expression: String?,
    systemUrl: String?,
    val expressionDescription: String?,
    name: String?,
    val expressionLanguage: String?,
    val code: ConceptDef?,
) : JvmSerializable {
    val expression: String = requireNonBlank(expression, "expression")
    val systemUrl: String = requireNonBlank(systemUrl, "systemUrl")
    val name: String = requireNonBlank(name, "name")

    companion object {
        const val EXTENSION_URL = "http://hl7.org/fhir/StructureDefinition/cqf-supportingEvidence"

        private fun requireNonBlank(value: String?, fieldName: String): String {
            if (value == null) {
                throw MeasureValidationException("$fieldName must not be null")
            }
            if (value.isBlank()) {
                throw MeasureValidationException("$fieldName must not be blank")
            }
            return value
        }
    }
}

/**
 * How much supporting evidence a MeasureReport carries. Governs what reaches the report, not what
 * the CQL engine evaluates.
 */
enum class SupportingEvidenceMode {
    /** No supporting evidence is written, including evidence the measure declares. */
    OFF,

    /** Only evidence declared on a population through `cqf-supportingEvidenceDefinition`. */
    DECLARED,

    /** Declared evidence, plus one report-level entry per other evaluated expression. */
    ALL_EXPRESSIONS,
}
