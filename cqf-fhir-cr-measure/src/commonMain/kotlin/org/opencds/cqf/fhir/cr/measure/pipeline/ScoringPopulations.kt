package org.opencds.cqf.fhir.cr.measure.pipeline

import org.opencds.cqf.fhir.cr.measure.common.GroupDef
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DATEOFCOMPLIANCE
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCEPTION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCLUSION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATIONEXCLUSION
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOREXCLUSION
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring
import org.opencds.cqf.fhir.cr.measure.common.MeasureValidationException

/** Which populations a group must have, and which others it can have, for its kind of scoring. */
internal enum class ScoringPopulations(
    private val scoring: String,
    private val required: Set<MeasurePopulationType>,
    private val optional: Set<MeasurePopulationType>,
) {
    PROPORTION(
        "proportion",
        setOf(INITIALPOPULATION, NUMERATOR, DENOMINATOR),
        setOf(DENOMINATOREXCLUSION, DENOMINATOREXCEPTION, NUMERATOREXCLUSION, DATEOFCOMPLIANCE),
    ),
    RATIO(
        "ratio",
        setOf(INITIALPOPULATION, NUMERATOR, DENOMINATOR),
        setOf(DENOMINATOREXCLUSION, NUMERATOREXCLUSION, MEASUREOBSERVATION, DATEOFCOMPLIANCE),
    ),
    // The specification also requires a measure observation
    CONTINUOUSVARIABLE(
        "continuous-variable",
        setOf(INITIALPOPULATION, MEASUREPOPULATION),
        setOf(MEASUREPOPULATIONEXCLUSION, MEASUREOBSERVATION),
    ),
    COHORT("cohort", setOf(INITIALPOPULATION), emptySet());

    companion object {
        private fun of(scoring: MeasureScoring?): ScoringPopulations =
            when (scoring) {
                MeasureScoring.PROPORTION -> PROPORTION
                MeasureScoring.RATIO -> RATIO
                MeasureScoring.CONTINUOUSVARIABLE -> CONTINUOUSVARIABLE
                MeasureScoring.COHORT -> COHORT
                null -> throw MeasureValidationException("The group has no scoring")
            }

        fun validate(group: GroupDef) {
            val populations = of(group.measureScoring)
            for (population in group.populations) {
                val type = population.type
                if (type !in populations.required && type !in populations.optional) {
                    throw UnsupportedOperationException(
                        "MeasurePopulationType: ${type.toCode()}, is not a member of allowed '${populations.scoring}' populations."
                    )
                }
            }
            for (type in populations.required) {
                if (!group.hasPopulationType(type)) {
                    throw UnsupportedOperationException(
                        "'${populations.scoring}' measure is missing required population: ${type.toCode()}."
                    )
                }
            }
        }
    }
}
