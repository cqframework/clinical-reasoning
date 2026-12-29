package org.opencds.cqf.fhir.cr.measure.core

import org.opencds.cqf.fhir.cr.measure.core.MeasurePopulationType.DATEOFCOMPLIANCE
import org.opencds.cqf.fhir.cr.measure.core.MeasurePopulationType.DENOMINATOR
import org.opencds.cqf.fhir.cr.measure.core.MeasurePopulationType.DENOMINATOREXCEPTION
import org.opencds.cqf.fhir.cr.measure.core.MeasurePopulationType.DENOMINATOREXCLUSION
import org.opencds.cqf.fhir.cr.measure.core.MeasurePopulationType.INITIALPOPULATION
import org.opencds.cqf.fhir.cr.measure.core.MeasurePopulationType.MEASUREOBSERVATION
import org.opencds.cqf.fhir.cr.measure.core.MeasurePopulationType.MEASUREPOPULATION
import org.opencds.cqf.fhir.cr.measure.core.MeasurePopulationType.MEASUREPOPULATIONEXCLUSION
import org.opencds.cqf.fhir.cr.measure.core.MeasurePopulationType.NUMERATOR
import org.opencds.cqf.fhir.cr.measure.core.MeasurePopulationType.NUMERATOREXCLUSION

/** Which populations a group must have, and which others it can have, for its kind of scoring. */
internal enum class ScoringPopulations(
    private val required: Set<MeasurePopulationType>,
    private val optional: Set<MeasurePopulationType>,
) {
    PROPORTION(
        setOf(INITIALPOPULATION, NUMERATOR, DENOMINATOR),
        setOf(DENOMINATOREXCLUSION, DENOMINATOREXCEPTION, NUMERATOREXCLUSION, DATEOFCOMPLIANCE),
    ),
    RATIO(
        setOf(INITIALPOPULATION, NUMERATOR, DENOMINATOR),
        setOf(DENOMINATOREXCLUSION, NUMERATOREXCLUSION, MEASUREOBSERVATION, DATEOFCOMPLIANCE),
    ),
    // The specification also requires a measure observation
    CONTINUOUSVARIABLE(
        setOf(INITIALPOPULATION, MEASUREPOPULATION),
        setOf(MEASUREPOPULATIONEXCLUSION, MEASUREOBSERVATION),
    ),
    COHORT(setOf(INITIALPOPULATION), emptySet());

    /**
     * Those whose criteria decide which items count, in the order of the enumeration. That is also
     * the order of a subject's items.
     */
    val classified: List<MeasurePopulationType> =
        MeasurePopulationType.entries.filter {
            (it in required || it in optional) && it != MEASUREOBSERVATION && it != DATEOFCOMPLIANCE
        }

    companion object {
        fun of(scoring: MeasureScoring): ScoringPopulations =
            when (scoring) {
                MeasureScoring.PROPORTION -> PROPORTION
                MeasureScoring.RATIO -> RATIO
                MeasureScoring.CONTINUOUSVARIABLE -> CONTINUOUSVARIABLE
                MeasureScoring.COHORT -> COHORT
            }

        fun check(group: GroupDef) {
            val populations = of(group.measureScoring)
            val scoring = group.measureScoring.toCode()
            for (population in group.populations) {
                val type = population.type
                if (type !in populations.required && type !in populations.optional) {
                    throw UnsupportedOperationException(
                        "MeasurePopulationType: ${type.toCode()}, is not a member of allowed '$scoring' populations."
                    )
                }
            }
            for (type in populations.required) {
                if (!group.hasPopulationType(type)) {
                    throw UnsupportedOperationException(
                        "'$scoring' measure is missing required population: ${type.toCode()}."
                    )
                }
            }
        }
    }
}
