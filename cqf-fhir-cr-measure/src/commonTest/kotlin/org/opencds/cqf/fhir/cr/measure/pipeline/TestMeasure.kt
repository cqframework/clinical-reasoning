package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.fhir.cr.measure.MeasureStratifierType
import org.opencds.cqf.fhir.cr.measure.common.CodeDef
import org.opencds.cqf.fhir.cr.measure.common.CompositeEvaluationResultsPerMeasure
import org.opencds.cqf.fhir.cr.measure.common.ContinuousVariableObservationAggregateMethod
import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue
import org.opencds.cqf.fhir.cr.measure.common.GroupDef
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring
import org.opencds.cqf.fhir.cr.measure.common.ObservationAccumulator
import org.opencds.cqf.fhir.cr.measure.common.ObservationEntry
import org.opencds.cqf.fhir.cr.measure.common.PopulationBasisValidator
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.common.QuantityDef
import org.opencds.cqf.fhir.cr.measure.common.SdeDef
import org.opencds.cqf.fhir.cr.measure.common.StratifierComponentDef
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef
import org.opencds.cqf.fhir.cr.measure.common.SubjectResultsConsumer
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode
import org.opencds.cqf.fhir.cr.measure.common.TestModel
import org.opencds.cqf.fhir.cr.measure.common.cql

/**
 * A measure of one group, and what CQL returned for some members. [score] takes them through the
 * pipeline. Every population's expression is named after its code.
 */
class TestMeasure(private val scoring: MeasureScoring?, basis: String) {

    private val basis = CodeDef(null, basis)
    private var improvement = "increase"
    private val populations = ArrayList<PopulationDef>()
    private val stratifiers = ArrayList<StratifierDef>()
    private val sdes = ArrayList<SdeDef>()
    private val results = LinkedHashMap<String, CqlEvaluationResult>()

    fun improvesWhen(notation: String) = apply { improvement = notation }

    fun populations(vararg types: MeasurePopulationType) = apply {
        types.mapTo(populations) {
            PopulationDef(it.toCode(), null, it, it.toCode(), basis, null, null, emptyList())
        }
    }

    /**
     * An observation of the items in a population, with the id and expression
     * `observe-<population>`.
     */
    fun observation(
        of: MeasurePopulationType,
        method: ContinuousVariableObservationAggregateMethod,
    ) = apply {
        val name = "observe-${of.toCode()}"
        populations +=
            PopulationDef(
                name,
                null,
                MeasurePopulationType.MEASUREOBSERVATION,
                name,
                basis,
                of.toCode(),
                method,
                emptyList(),
            )
    }

    fun stratifier(vararg componentExpressions: String) = apply {
        stratifiers +=
            StratifierDef(
                "stratifier",
                null,
                null,
                if (basis.code == "boolean") MeasureStratifierType.VALUE
                else MeasureStratifierType.NON_SUBJECT_VALUE,
                componentExpressions.map { StratifierComponentDef(it, null, it) },
            )
    }

    fun criteriaStratifier(expression: String) = apply {
        stratifiers += StratifierDef("stratifier", null, expression, MeasureStratifierType.CRITERIA)
    }

    fun sde(expression: String) = apply { sdes += SdeDef(expression, null, expression) }

    /** What CQL returned for one member. */
    inner class Member internal constructor(id: String) {
        private val result = CqlEvaluationResult()

        init {
            results["Patient/$id"] = result
            returned("Patient", "the subject $id")
        }

        fun returned(expression: String, value: Any?) = apply {
            result.addExpressionResult(CqlExpressionValue.ofRaw(expression, cql(value), null))
        }

        fun returned(population: MeasurePopulationType, vararg items: Any?) =
            returned(population.toCode(), items.toList())

        /** That the criteria of these populations were true, and of all others false. */
        fun isIn(vararg types: MeasurePopulationType) = apply {
            populations
                .filter { it.type != MeasurePopulationType.MEASUREOBSERVATION }
                .forEach { returned(it.type.toCode(), it.type in types) }
        }

        /** What the observation function returned for items of a population. */
        fun observed(population: MeasurePopulationType, vararg observations: Pair<Any?, Double>) =
            returned(
                "${population.toCode()}-observe-${population.toCode()}",
                ObservationAccumulator(
                    observations.map { (item, value) -> ObservationEntry(item, QuantityDef(value)) }
                ),
            )

        /** The item of a boolean basis, for [observed]. */
        fun subject(): Any? = result["Patient"]!!.raw

        fun and(id: String) = Member(id)

        fun score() = this@TestMeasure.score()
    }

    fun member(id: String) = Member(id)

    fun definition(): MeasureDef {
        val group =
            GroupDef(
                "group",
                null,
                stratifiers,
                populations,
                scoring,
                true,
                CodeDef(null, improvement),
                basis,
            )
        return MeasureDef("Measure/m", "http://example.com/Measure/m", null, listOf(group), sdes)
    }

    /** The first report's scores. */
    fun score(evalType: MeasureEvalType = MeasureEvalType.POPULATION): ScoredMeasure =
        all(evalType).first()

    fun all(
        evalType: MeasureEvalType,
        observer: SubjectResultsConsumer = SubjectResultsConsumer { _, _ -> },
    ): List<ScoredMeasure> {
        val definition = definition()
        val plan = EvaluationPlan(listOf(definition), evalType, SupportingEvidenceMode.OFF)
        val pipeline = MeasurePipeline(TestModel, plan, Validator, EvidenceEncoder.NONE)
        val members =
            MemberResults.of(
                CompositeEvaluationResultsPerMeasure.of(definition, results),
                results.keys,
            )
        val scored = ArrayList<ScoredMeasure>()
        pipeline.run(members.onEach(observer)) { _, measures -> scored += measures }
        return scored
    }

    private object Validator : PopulationBasisValidator {
        override fun allowedStratifierValueTypes(): Set<String> = setOf("FHIR.Identifier")

        override fun isResourceType(name: String): Boolean = name == "Encounter"
    }
}
