package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.cql.engine.runtime.Date as CqlDate
import org.opencds.cqf.cql.engine.runtime.DateTime
import org.opencds.cqf.cql.engine.runtime.Interval
import org.opencds.cqf.cql.engine.runtime.Value
import org.opencds.cqf.cql.engine.util.Date
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DATEOFCOMPLIANCE
import org.opencds.cqf.fhir.cr.measure.common.MeasureValidationException
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceValueFilter
import org.opencds.cqf.fhir.cr.measure.pipeline.IndividualDetails.ComplianceDates
import org.opencds.cqf.fhir.cr.measure.pipeline.IndividualDetails.PopulationDetails

/**
 * Makes what only individual reports show: why the subject is in each population. A subject counts
 * without its evidence, so whatever fails here leaves only that out.
 */
internal class IndividualEvidence(
    private val current: SubjectMeasure,
    private val groups: List<SubjectGroup>,
    private val values: FhirValues,
    private val evidenceMode: SupportingEvidenceMode,
) {
    fun details(): IndividualDetails =
        IndividualDetails(
            groups.map(::populations),
            current.measure.sdes.map { current.results[it.expression].evaluatedReferences },
            undeclared(),
        )

    private fun populations(group: SubjectGroup): List<PopulationDetails> {
        val populations = group.definition.populations
        current.attempt(Stage.EVIDENCE, ifFailed = Unit) {
            populations.flatMap { it.supportingEvidenceDefs }.forEach(::checkHasResult)
        }
        return populations.map { population ->
            PopulationDetails(
                group.evaluatedReferences(population),
                population.supportingEvidenceDefs.map {
                    current.attempt(Stage.EVIDENCE, ifFailed = null) { encode(it) }
                },
                if (population.type == DATEOFCOMPLIANCE && group.membership != null)
                    current.attempt(Stage.EVIDENCE, ifFailed = null) { complianceDates(population) }
                else null,
            )
        }
    }

    private fun checkHasResult(evidence: SupportingEvidenceDef) {
        if (current.results[evidence.expression] == null) {
            throw MeasureValidationException(
                "Supporting Evidence defined expression: '${evidence.expression}', is not found in Evaluation Results"
            )
        }
    }

    private fun encode(evidence: SupportingEvidenceDef): String? =
        if (evidenceMode == SupportingEvidenceMode.OFF) null
        else values.model.encodeEvidence(evidence, current.results[evidence.expression]?.raw)

    private fun complianceDates(population: PopulationDef): ComplianceDates? {
        val interval = current.results[population.expression]?.raw as? Interval ?: return null
        val start = interval.start ?: return null
        return ComplianceDates(toDate(start), toDate(interval.end))
    }

    private fun toDate(value: Value?): Date? =
        when (value) {
            null -> null
            is DateTime -> value.toJavaDate()
            is CqlDate -> value.toJavaDate()
            else ->
                throw IllegalArgumentException(
                    "Date of compliance should be an interval of CQL DateTime or Date"
                )
        }

    /**
     * Results of the expressions that the measure does not declare as evidence, if they are wanted.
     */
    private fun undeclared(): Map<String, String> =
        if (evidenceMode == SupportingEvidenceMode.ALL_EXPRESSIONS)
            current.attempt(Stage.EVIDENCE, ifFailed = emptyMap(), ::encodeUndeclared)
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
