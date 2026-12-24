package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.cql.engine.runtime.Date as CqlDate
import org.opencds.cqf.cql.engine.runtime.DateTime
import org.opencds.cqf.cql.engine.runtime.Interval
import org.opencds.cqf.cql.engine.runtime.Value
import org.opencds.cqf.cql.engine.util.Date
import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage
import org.opencds.cqf.fhir.cr.measure.common.FunctionResultEntry
import org.opencds.cqf.fhir.cr.measure.common.GroupDef
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DATEOFCOMPLIANCE
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring
import org.opencds.cqf.fhir.cr.measure.common.MeasureValidationException
import org.opencds.cqf.fhir.cr.measure.common.ObservationEntry
import org.opencds.cqf.fhir.cr.measure.common.PopulationBasisValidator
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.common.QuantityDef
import org.opencds.cqf.fhir.cr.measure.common.SubjectMembership
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode
import org.opencds.cqf.fhir.cr.measure.common.reference
import org.opencds.cqf.fhir.cr.measure.pipeline.IndividualDetails.ComplianceDates
import org.opencds.cqf.fhir.cr.measure.pipeline.IndividualDetails.PopulationDetails
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.GroupResult
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ItemRow
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.Members
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservationRow
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservedValue
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratifierResult

/**
 * Makes one member's rows for one group, from which items count and what functions returned for
 * them. It holds CQL values, and lives only until the rows have been taken from it. If evaluation
 * fails part of the way, the rows have what was evaluated before that.
 */
internal class GroupEvaluation(
    private val plan: EvaluationPlan,
    private val values: FhirValues,
    private val evidenceEncoder: EvidenceEncoder,
    val group: GroupDef,
    private val subjectId: String,
    val results: CqlEvaluationResult,
    private val membership: SubjectMembership,
    private val functions: GroupFunctions,
) {
    private var valid = false

    // Until then nothing does, so that a group with an invalid definition has no counts
    private var counts = false

    // Only for populations with observations that count
    private val observations = HashMap<PopulationDef, List<ObservationEntry>>()
    private var complianceDates: ComplianceDates? = null

    fun evaluate(measure: MeasureDef, validator: PopulationBasisValidator) {
        validator.validateGroupPopulations(measure, group, results)
        validator.validateStratifiers(measure, group, results)
        valid = true

        ScoringPopulations.validate(group)
        // Looked up first, because an invalid definition means that the group cannot be evaluated
        val observed = observationsThatCount()
        counts = true
        for (observation in observed) {
            val entries = functions.observationsOf(observation).entries
            if (entries.isNotEmpty()) {
                observations[observation] = entries
            }
        }
        if (plan.isIndividual()) {
            findComplianceDates()
            checkEvidence()
        }
    }

    private fun observationsThatCount(): List<PopulationDef> =
        when (group.measureScoring) {
            MeasureScoring.PROPORTION,
            MeasureScoring.RATIO -> {
                val ofNumerator = observationOf(group.getSingle(NUMERATOR))
                val ofDenominator = observationOf(group.getSingle(DENOMINATOR))
                val defined = group.getPopulationDefs(MEASUREOBSERVATION).size
                if (defined != 0 && defined != 2) {
                    throw MeasureValidationException(
                        "Ratio Continuous Variable requires 2 Measure Observations defined, you have: $defined"
                    )
                }
                if (ofNumerator == null || ofDenominator == null) emptyList()
                else listOf(ofNumerator, ofDenominator)
            }
            MeasureScoring.CONTINUOUSVARIABLE -> listOfNotNull(group.getSingle(MEASUREOBSERVATION))
            else -> emptyList()
        }

    private fun observationOf(population: PopulationDef?): PopulationDef? {
        for (observation in group.getPopulationDefs(MEASUREOBSERVATION)) {
            if (observation.criteriaReference == null) {
                throw MeasureValidationException("Criteria reference is null on PopulationDef")
            }
            if (observation.criteriaReference == population?.id) {
                return observation
            }
        }
        return null
    }

    private fun findComplianceDates() {
        val population = group.getSingle(DATEOFCOMPLIANCE) ?: return
        val interval = results[population.expression]!!.raw as? Interval ?: return
        val start = interval.start ?: return
        complianceDates = ComplianceDates(toDate(start), toDate(interval.end))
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

    private fun checkEvidence() {
        for (evidence in group.populations.flatMap { it.supportingEvidenceDefs }) {
            if (results[evidence.expression] == null) {
                throw MeasureValidationException(
                    "Supporting Evidence defined expression: '${evidence.expression}', is not found in Evaluation Results"
                )
            }
        }
    }

    /** The value that a function gave to each item, or null if the expression is not a function. */
    fun valuesOf(expression: String?): List<FunctionResultEntry>? = functions.valuesOf(expression)

    /** The member's items that count in the population. */
    fun itemsIn(population: PopulationDef): Set<CqlExpressionValue> =
        if (counts) membership.itemsIn(population).orEmpty() else emptySet()

    fun observationsIn(population: PopulationDef): List<ObservationEntry> =
        observations[population].orEmpty()

    fun isMemberIn(population: PopulationDef): Boolean =
        population in observations || itemsIn(population).isNotEmpty()

    /**
     * What the member's items in the population are counted by, or for observations, their inputs.
     */
    fun itemKeys(population: PopulationDef): List<String> {
        val items =
            if (population.type == MEASUREOBSERVATION)
                observationsIn(population).map { it.inputResource }
            else itemsIn(population).map { it.raw }
        return items.mapNotNull(values::itemKey)
    }

    fun members(resources: List<String>): Members =
        if (plan.listsMembers()) Members(setOf(subjectId), resources) else Members.NONE

    fun rows(errors: MemberErrors): GroupResult {
        if (!valid) {
            return GroupResult(emptyList(), emptyList(), emptyList(), emptyList())
        }
        val stratification = Stratification(this, values)
        return GroupResult(
            itemRows(),
            observationRows(),
            group.stratifiers.map { stratifier ->
                errors.orElse(StratifierResult(false, emptyList()), Stage.STRATIFICATION) {
                    stratification.stratify(stratifier)
                }
            },
            if (plan.listsMembers()) group.populations.map(::membersOf) else emptyList(),
        )
    }

    private fun itemRows(): List<ItemRow> =
        (if (counts) membership.items else emptyList()).map {
            ItemRow(
                if (group.isBooleanBasis) subjectId else values.itemKey(it.value.raw),
                it.populations,
            )
        }

    private fun observationRows(): List<ObservationRow> =
        group.populations.flatMapIndexed { i, population ->
            observationsIn(population).map {
                ObservationRow(i, values.itemKey(it.inputResource), observed(it.observation))
            }
        }

    private fun membersOf(population: PopulationDef): Members {
        if (!isMemberIn(population)) {
            return Members.NONE
        }
        return members(
            itemsIn(population)
                .map { it.raw }
                .filter(values::isResource)
                .mapNotNull(values::itemKey)
        )
    }

    fun details(errors: MemberErrors): List<PopulationDetails> =
        group.populations.map { population ->
            PopulationDetails(
                evaluatedReferences(population),
                population.supportingEvidenceDefs.map {
                    errors.orElse(null, Stage.EVIDENCE) { encode(it) }
                },
                complianceDates.takeIf { population.type == DATEOFCOMPLIANCE },
            )
        }

    private fun encode(evidence: SupportingEvidenceDef): String? =
        if (plan.evidenceMode == SupportingEvidenceMode.OFF) null
        else evidenceEncoder.encode(evidence, results[evidence.expression]?.raw)

    /** The resources that CQL used to decide who is in the population. */
    fun evaluatedReferences(population: PopulationDef): Set<String> {
        if (!counts || population.type == DATEOFCOMPLIANCE) {
            return emptySet()
        }
        return if (population.type == MEASUREOBSERVATION)
            functions.observationsOf(population).references
        else references(results[population.expression])
    }

    companion object {
        fun observed(quantity: QuantityDef?): ObservedValue =
            ObservedValue(quantity != null, quantity?.value)

        fun references(result: CqlExpressionValue?): Set<String> =
            result?.evaluatedResources.orEmpty().mapNotNullTo(LinkedHashSet()) {
                (it as? ClassInstance)?.reference
            }
    }
}
