package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage
import org.opencds.cqf.fhir.cr.measure.common.SdeDef
import org.opencds.cqf.fhir.cr.measure.common.reference
import org.opencds.cqf.fhir.cr.measure.pipeline.FhirValues.Described
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.SdeResource
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureRows.SdeRow

/** Makes one subject's rows of supplemental data, which has no influence on what counts. */
internal class SupplementalData(
    private val current: SubjectMeasure,
    private val values: FhirValues,
) {
    /**
     * @param groups whose criteria used resources that a report refers to, and so does not contain
     */
    fun rows(groups: List<SubjectGroup>): List<SdeRow> {
        val sdes = current.measure.sdes
        if (sdes.isEmpty()) {
            return emptyList()
        }
        val evaluated = HashSet<String>()
        for (group in groups) {
            group.definition.populations.forEach { evaluated += group.evaluatedReferences(it) }
        }
        val rows = ArrayList<SdeRow>()
        sdes.forEachIndexed { i, sde ->
            val result = resultOf(sde)
            if (result != null) {
                // Those that this element used are referred to by it and by the elements after it
                evaluated += result.evaluatedReferences
                rows +=
                    current.attempt(Stage.SUPPLEMENTAL_DATA, ifFailed = emptyList()) {
                        rowsOf(i, result, evaluated)
                    }
            }
        }
        return rows
    }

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
}
