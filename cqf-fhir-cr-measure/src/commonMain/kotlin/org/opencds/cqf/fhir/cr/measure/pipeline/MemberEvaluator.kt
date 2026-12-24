package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage
import org.opencds.cqf.fhir.cr.measure.common.ExpressionResultNotFoundException
import org.opencds.cqf.fhir.cr.measure.common.FhirModel
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef
import org.opencds.cqf.fhir.cr.measure.common.PopulationBasisValidator
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceValueFilter
import org.opencds.cqf.fhir.cr.measure.common.reference
import org.opencds.cqf.fhir.cr.measure.pipeline.FhirValues.Described
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeResource
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.SdeRow

/**
 * Turns one member's CQL results for a measure into rows. Nothing is kept from one member to the
 * next.
 */
internal class MemberEvaluator(
    private val model: FhirModel,
    private val validator: PopulationBasisValidator,
    private val plan: EvaluationPlan,
    private val evidenceEncoder: EvidenceEncoder,
) {
    private val values = FhirValues(model)

    /**
     * @param subjectId such as `Patient/123`
     * @param cqlErrors what went wrong while evaluating the CQL
     */
    fun evaluate(
        measure: MeasureDef,
        subjectId: String,
        results: CqlEvaluationResult,
        cqlErrors: List<EvaluationError>,
    ): MeasureResult {
        val errors = MemberErrors(subjectId, cqlErrors)
        val sdeResults = ArrayList<CqlExpressionValue>()
        val groups =
            measure.groups.map {
                GroupEvaluation(plan, values, evidenceEncoder, it, subjectId, results)
            }
        // What was evaluated before a failure still counts
        val hasSdes =
            errors.record(Stage.SUPPLEMENTAL_DATA) {
                measure.sdes.forEach {
                    sdeResults +=
                        results[it.expression]
                            ?: throw ExpressionResultNotFoundException("SDE", it.expression)
                }
            }
        if (hasSdes) {
            errors.record(Stage.MEMBERSHIP) { groups.forEach { it.evaluate(measure, validator) } }
        }

        val groupRows = groups.map { it.rows(errors) }
        val sdeRows = sdeRows(sdeResults, groups, errors)
        val details =
            if (plan.isIndividual())
                IndividualDetails(
                    groups.map { it.details(errors) },
                    measure.sdes.map { GroupEvaluation.references(results[it.expression]) },
                    errors.orElse(emptyMap(), Stage.EVIDENCE) {
                        undeclaredEvidence(measure, results)
                    },
                )
            else null
        return MeasureResult(groupRows, sdeRows, errors.all(), details)
    }

    private fun sdeRows(
        sdeResults: List<CqlExpressionValue>,
        groups: List<GroupEvaluation>,
        errors: MemberErrors,
    ): List<SdeRow> {
        if (sdeResults.isEmpty()) {
            return emptyList()
        }
        val evaluated = HashSet<String>()
        for (group in groups) {
            group.group.populations.forEach { evaluated += group.evaluatedReferences(it) }
        }
        return sdeResults.flatMapIndexed { sde, result ->
            evaluated += GroupEvaluation.references(result)
            errors.orElse(emptyList(), Stage.SUPPLEMENTAL_DATA) { rowsOf(sde, result, evaluated) }
        }
    }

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
     * Results of the expressions that the measure does not declare as evidence, if the plan wants
     * them.
     */
    private fun undeclaredEvidence(
        measure: MeasureDef,
        results: CqlEvaluationResult,
    ): Map<String, String> {
        if (plan.evidenceMode != SupportingEvidenceMode.ALL_EXPRESSIONS) {
            return emptyMap()
        }
        val declared =
            measure.groups
                .flatMap { it.populations }
                .flatMap { it.supportingEvidenceDefs }
                .mapTo(HashSet()) { it.expression }
        val evidence = LinkedHashMap<String, String>()
        results.expressionResults
            .filter { !it.expressionName.isNullOrBlank() && it.expressionName !in declared }
            .distinctBy { it.expressionName }
            .sortedBy { it.expressionName }
            .filter { SupportingEvidenceValueFilter.isSupported(it.raw, model) }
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
                evidenceEncoder.encode(definition, it.raw)?.let { text -> evidence[name] = text }
            }
        return evidence
    }
}
