package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DATEOFCOMPLIANCE;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCEPTION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCLUSION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATIONEXCLUSION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOREXCLUSION;

import java.util.EnumSet;
import java.util.Set;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring;

/** Which populations a group must have, and which others it can have, for its kind of scoring. */
enum ScoringPopulations {
    PROPORTION(
            "proportion",
            EnumSet.of(INITIALPOPULATION, DENOMINATOR, NUMERATOR),
            EnumSet.of(DENOMINATOREXCLUSION, DENOMINATOREXCEPTION, NUMERATOREXCLUSION, DATEOFCOMPLIANCE)),
    RATIO(
            "ratio",
            EnumSet.of(INITIALPOPULATION, DENOMINATOR, NUMERATOR),
            EnumSet.of(DENOMINATOREXCLUSION, NUMERATOREXCLUSION, MEASUREOBSERVATION, DATEOFCOMPLIANCE)),
    // The specification also requires a measure observation
    CONTINUOUSVARIABLE(
            "continuous-variable",
            EnumSet.of(INITIALPOPULATION, MEASUREPOPULATION),
            EnumSet.of(MEASUREPOPULATIONEXCLUSION, MEASUREOBSERVATION)),
    COHORT("cohort", EnumSet.of(INITIALPOPULATION), EnumSet.noneOf(MeasurePopulationType.class));

    private final String scoring;
    private final Set<MeasurePopulationType> required;
    private final Set<MeasurePopulationType> optional;

    ScoringPopulations(String scoring, Set<MeasurePopulationType> required, Set<MeasurePopulationType> optional) {
        this.scoring = scoring;
        this.required = required;
        this.optional = optional;
    }

    private static ScoringPopulations of(MeasureScoring scoring) {
        return switch (scoring) {
            case PROPORTION -> PROPORTION;
            case RATIO -> RATIO;
            case CONTINUOUSVARIABLE -> CONTINUOUSVARIABLE;
            case COHORT -> COHORT;
        };
    }

    static void validate(GroupDef group) {
        var populations = of(group.measureScoring());
        for (var population : group.populations()) {
            var type = population.type();
            if (!populations.required.contains(type) && !populations.optional.contains(type)) {
                throw new UnsupportedOperationException(
                        "MeasurePopulationType: %s, is not a member of allowed '%s' populations."
                                .formatted(type.toCode(), populations.scoring));
            }
        }
        for (var type : populations.required) {
            if (!group.hasPopulationType(type)) {
                throw new UnsupportedOperationException("'%s' measure is missing required population: %s."
                        .formatted(populations.scoring, type.toCode()));
            }
        }
    }
}
