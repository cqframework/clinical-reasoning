package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.cql.engine.runtime.ClassInstance
import org.opencds.cqf.fhir.cr.measure.MeasureStratifierType
import org.opencds.cqf.fhir.cr.measure.common.CheckedMeasure
import org.opencds.cqf.fhir.cr.measure.common.CodeDef
import org.opencds.cqf.fhir.cr.measure.common.ContinuousVariableObservationAggregateMethod
import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue
import org.opencds.cqf.fhir.cr.measure.common.GroupDef
import org.opencds.cqf.fhir.cr.measure.common.ItemFunctions
import org.opencds.cqf.fhir.cr.measure.common.MeasureChecks
import org.opencds.cqf.fhir.cr.measure.common.MeasureCql
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef
import org.opencds.cqf.fhir.cr.measure.common.SdeDef
import org.opencds.cqf.fhir.cr.measure.common.StratifierComponentDef
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef
import org.opencds.cqf.fhir.cr.measure.common.SubjectCql
import org.opencds.cqf.fhir.cr.measure.common.SubjectCqlSource
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode
import org.opencds.cqf.fhir.cr.measure.common.TestModel
import org.opencds.cqf.fhir.cr.measure.common.cql
import org.opencds.cqf.fhir.cr.measure.common.reference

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
    private val members = LinkedHashMap<String, Member>()

    /** Each call of a function, with the item. */
    val called = ArrayList<String>()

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
        private val results = ArrayList<CqlExpressionValue>()
        private val functions = HashMap<String, Map<Any?, Any?>>()

        init {
            members["Patient/$id"] = this
            returned("Patient", "the subject $id")
        }

        fun returned(expression: String, value: Any?) = apply {
            results += CqlExpressionValue.ofRaw(expression, cql(value), null)
        }

        /** What a function returns for each item. It fails for any other. */
        fun function(name: String, vararg valuesByItem: Pair<Any?, Any?>) = apply {
            functions[name] = valuesByItem.associate { (item, value) -> keyOf(item) to cql(value) }
        }

        // Separate instances can be the same resource, as a repository can return them
        private fun keyOf(item: Any?): Any? = (item as? ClassInstance)?.reference ?: item

        internal fun cql(): MeasureCql =
            MeasureCql(
                CqlEvaluationResult(results),
                emptyList(),
                object : ItemFunctions {
                    override fun isFunction(expression: String) = expression in functions

                    override fun call(function: String, item: Any?): CqlExpressionValue {
                        val key = keyOf(item)
                        called += "$function $key"
                        val values = functions.getValue(function)
                        check(key in values) { "$function failed for $key" }
                        return CqlExpressionValue.ofRaw(function, values[key], null)
                    }
                },
            )

        fun returned(population: MeasurePopulationType, vararg items: Any?) =
            returned(population.toCode(), items.toList())

        /** That the criteria of these populations were true, and of all others false. */
        fun isIn(vararg types: MeasurePopulationType) = apply {
            populations
                .filter { it.type != MeasurePopulationType.MEASUREOBSERVATION }
                .forEach { returned(it.type.toCode(), it.type in types) }
        }

        /** What the observation function returns for items of a population. */
        fun observed(population: MeasurePopulationType, vararg observations: Pair<Any?, Double>) =
            function(
                "observe-${population.toCode()}",
                *observations.map { (item, value) -> item to value.toString() }.toTypedArray(),
            )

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
        observer: MeasurePipeline.Observer = MeasurePipeline.Observer {},
    ): List<ScoredMeasure> {
        val scored = ArrayList<ScoredMeasure>()
        MeasurePipeline(Returned(), evalType, SupportingEvidenceMode.OFF, TestModel, observer)
            .evaluate(members.keys) { _, measures -> scored += measures }
        return scored
    }

    /** What CQL returned for each member, in place of an engine. */
    private inner class Returned : SubjectCqlSource {
        override fun check(): List<CheckedMeasure> =
            listOf(MeasureChecks(TestModel).check(definition(), null))

        override fun <T> evaluate(
            subjectId: String,
            measures: List<CheckedMeasure>,
            use: (SubjectCql) -> T,
        ): T {
            val cql =
                if (measures.single().isUsable) members.getValue(subjectId).cql()
                else MeasureCql.NONE
            return use(SubjectCql(subjectId, listOf(cql)))
        }
    }
}
