package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.cql.engine.runtime.Date as CqlDate
import org.opencds.cqf.cql.engine.runtime.DateTime
import org.opencds.cqf.cql.engine.runtime.Interval
import org.opencds.cqf.cql.engine.runtime.Value
import org.opencds.cqf.cql.engine.util.Date
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage
import org.opencds.cqf.fhir.cr.measure.common.FunctionResultEntry
import org.opencds.cqf.fhir.cr.measure.common.GroupDef
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DATEOFCOMPLIANCE
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION
import org.opencds.cqf.fhir.cr.measure.common.MeasureValidationException
import org.opencds.cqf.fhir.cr.measure.common.ObservationEntry
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.common.QuantityDef
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef
import org.opencds.cqf.fhir.cr.measure.common.SubjectMembership
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode
import org.opencds.cqf.fhir.cr.measure.common.reference
import org.opencds.cqf.fhir.cr.measure.pipeline.IndividualDetails.ComplianceDates
import org.opencds.cqf.fhir.cr.measure.pipeline.IndividualDetails.PopulationDetails
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.GroupResult
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ItemRow
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.Listed
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservationRow
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservedValue
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.StratifierResult

/**
 * Makes one subject's rows for one group, from which items count and what functions returned for
 * them.
 */
internal class GroupRows(
    private val current: SubjectMeasure,
    val definition: GroupDef,
    private val membership: SubjectMembership,
    private val functions: GroupFunctions,
    private val values: FhirValues,
    private val listsSubjects: Boolean,
) {
    private val isClassified = membership !== SubjectMembership.NONE

    fun rows(): GroupResult {
        if (!isClassified) {
            return GroupResult(emptyList(), emptyList(), emptyList(), emptyList())
        }
        val stratification = Stratification(this, values)
        return GroupResult(
            itemRows(),
            observationRows(),
            definition.stratifiers.map { stratifier ->
                current.errors.orElse(StratifierResult(false, emptyList()), Stage.STRATIFICATION) {
                    stratification.stratify(stratifier)
                }
            },
            if (listsSubjects) definition.populations.map(::listedIn) else emptyList(),
        )
    }

    private fun itemRows(): List<ItemRow> =
        membership.items.map {
            ItemRow(
                if (definition.isBooleanBasis) current.subjectId else values.itemKey(it.value.raw),
                it.populations,
            )
        }

    private fun observationRows(): List<ObservationRow> =
        definition.populations.flatMapIndexed { i, population ->
            observationsIn(population).map {
                ObservationRow(i, values.itemKey(it.inputResource), observed(it.observation))
            }
        }

    private fun listedIn(population: PopulationDef): Listed {
        if (!isIn(population)) {
            return Listed.NONE
        }
        return listed(
            itemsIn(population)
                .map { it.raw }
                .filter(values::isResource)
                .mapNotNull(values::itemKey)
        )
    }

    // For the strata

    /** Only finds what could not be known from the types that CQL declares. */
    fun checkTypes(stratifier: StratifierDef) {
        val url = current.measure.url
        if (stratifier.isCriteriaStratifier) {
            values.types.checkCriteria(url, definition, stratifier, resultOf(stratifier.expression))
        } else {
            stratifier.components.forEach {
                values.types.checkValue(url, definition, stratifier, it, resultOf(it.expression))
            }
        }
    }

    fun resultOf(expression: String?): CqlExpressionValue? = current.results[expression]

    /** The value that a function gave to each item, or null if the expression is not a function. */
    fun valuesOf(expression: String?): List<FunctionResultEntry>? = functions.valuesOf(expression)

    /** The subject's items that count in the population. */
    fun itemsIn(population: PopulationDef): Set<CqlExpressionValue> =
        membership.itemsIn(population).orEmpty()

    fun observationsIn(population: PopulationDef): List<ObservationEntry> =
        functions.observationsOf(population).entries

    fun isIn(population: PopulationDef): Boolean =
        observationsIn(population).isNotEmpty() || itemsIn(population).isNotEmpty()

    /**
     * What the subject's items in the population are counted by, or for observations, their inputs.
     */
    fun itemKeys(population: PopulationDef): List<String> {
        val items =
            if (population.type == MEASUREOBSERVATION)
                observationsIn(population).map { it.inputResource }
            else itemsIn(population).map { it.raw }
        return items.mapNotNull(values::itemKey)
    }

    fun listed(resources: List<String>): Listed =
        if (listsSubjects) Listed(setOf(current.subjectId), resources) else Listed.NONE

    // For individual reports

    fun details(evidenceMode: SupportingEvidenceMode): List<PopulationDetails> {
        val errors = current.errors
        errors.record(Stage.EVIDENCE, ::checkEvidence)
        return definition.populations.map { population ->
            PopulationDetails(
                evaluatedReferences(population),
                population.supportingEvidenceDefs.map {
                    errors.orElse(null, Stage.EVIDENCE) { encode(it, evidenceMode) }
                },
                if (population.type == DATEOFCOMPLIANCE)
                    errors.orElse(null, Stage.EVIDENCE) { complianceDates(population) }
                else null,
            )
        }
    }

    /**
     * A subject counts without its evidence, so it is not an error of the measure if there is none.
     */
    private fun checkEvidence() {
        for (evidence in definition.populations.flatMap { it.supportingEvidenceDefs }) {
            if (resultOf(evidence.expression) == null) {
                throw MeasureValidationException(
                    "Supporting Evidence defined expression: '${evidence.expression}', is not found in Evaluation Results"
                )
            }
        }
    }

    private fun encode(
        evidence: SupportingEvidenceDef,
        evidenceMode: SupportingEvidenceMode,
    ): String? =
        if (evidenceMode == SupportingEvidenceMode.OFF) null
        else values.model.encodeEvidence(evidence, resultOf(evidence.expression)?.raw)

    private fun complianceDates(population: PopulationDef): ComplianceDates? {
        if (!isClassified) {
            return null
        }
        val interval = resultOf(population.expression)?.raw as? Interval ?: return null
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

    /** The resources that CQL used to decide who is in the population. */
    fun evaluatedReferences(population: PopulationDef): Set<String> =
        when {
            !isClassified || population.type == DATEOFCOMPLIANCE -> emptySet()
            population.type == MEASUREOBSERVATION -> functions.observationsOf(population).references
            else -> references(resultOf(population.expression))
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
