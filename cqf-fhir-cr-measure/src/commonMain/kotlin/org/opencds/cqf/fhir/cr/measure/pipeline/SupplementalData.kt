package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage
import org.opencds.cqf.fhir.cr.measure.common.SdeDef
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceValueFilter
import org.opencds.cqf.fhir.cr.measure.common.reference
import org.opencds.cqf.fhir.cr.measure.pipeline.FhirValues.Described
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeResource
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeRow

/**
 * What one subject's CQL returned that is reported besides groups. It has no influence on what
 * counts.
 */
internal class SupplementalData(
    private val current: SubjectMeasure,
    private val values: FhirValues,
) {
    /**
     * @param groups whose criteria used resources that a report refers to, and so does not contain
     */
    fun rows(groups: List<GroupRows>): List<SdeRow> {
        val sdes = current.measure.sdes
        if (sdes.isEmpty()) {
            return emptyList()
        }
        val evaluated = HashSet<String>()
        for (group in groups) {
            group.definition.populations.forEach { evaluated += group.evaluatedReferences(it) }
        }
        return sdes.flatMapIndexed { i, sde ->
            val result = resultOf(sde)
            evaluated += GroupRows.references(result)
            if (result == null) emptyList()
            else
                current.errors.orElse(emptyList(), Stage.SUPPLEMENTAL_DATA) {
                    rowsOf(i, result, evaluated)
                }
        }
    }

    /** The resources that each element used. */
    fun references(): List<Set<String>> =
        current.measure.sdes.map { GroupRows.references(resultOf(it)) }

    private fun resultOf(sde: SdeDef): CqlExpressionValue? = current.results[sde.expression]

    private fun rowsOf(sde: Int, result: CqlExpressionValue, evaluated: Set<String>): List<SdeRow> =
        result
            .nonNullValues()
            .map(values::describe)
            .groupBy { it.key }
            .map { (key, same) ->
                SdeRow(
                    sde,
                    key,
                    same.first().text,
                    same.size.toLong(),
                    sdeResource(same.first(), evaluated),
                )
            }

    private fun sdeResource(value: Described, evaluated: Set<String>): SdeResource? {
        val resource = value.resource ?: return null
        val reference = checkNotNull(resource.reference)
        return SdeResource(reference, if (reference in evaluated) null else values.toJson(resource))
    }

    /**
     * Results of the expressions that the measure does not declare as evidence, if they are wanted.
     */
    fun undeclaredEvidence(evidenceMode: SupportingEvidenceMode): Map<String, String> =
        if (evidenceMode == SupportingEvidenceMode.ALL_EXPRESSIONS)
            current.errors.orElse(emptyMap(), Stage.EVIDENCE, ::encodeUndeclared)
        else emptyMap()

    private fun encodeUndeclared(): Map<String, String> {
        val declared =
            current.measure.groups
                .flatMap { it.populations }
                .flatMap { it.supportingEvidenceDefs }
                .mapTo(HashSet()) { it.expression }
        val evidence = LinkedHashMap<String, String>()
        current.results.expressionResults
            .filter { !it.expressionName.isNullOrBlank() && it.expressionName !in declared }
            .distinctBy { it.expressionName }
            .sortedBy { it.expressionName }
            .filter { SupportingEvidenceValueFilter.isSupported(it.raw, values.model) }
            .forEach {
                val name = it.expressionName!!
                // Nobody has written a description, language or code for these
                val definition =
                    SupportingEvidenceDef(
                        name,
                        SupportingEvidenceDef.EXTENSION_URL,
                        null,
                        name,
                        null,
                        null,
                    )
                values.model.encodeEvidence(definition, it.raw)?.let { text ->
                    evidence[name] = text
                }
            }
        return evidence
    }
}
