package org.opencds.cqf.fhir.cr.measure.common;

import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCEPTION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.DENOMINATOREXCLUSION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.INITIALPOPULATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREPOPULATIONEXCLUSION;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOR;
import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.NUMERATOREXCLUSION;

import java.io.Serializable;
import java.util.EnumSet;
import java.util.Set;

/**
 * Decides which populations one item counts in, given the populations that CQL put it in. The item
 * is the subject for a boolean basis, and one resource or value otherwise.
 */
public interface MembershipRules extends Serializable {

    /** @param raw the populations whose criteria returned the item; not modified */
    Set<MeasurePopulationType> apply(Set<MeasurePopulationType> raw);

    /**
     * Whether a continuous variable measure's observations count only for items that are still in the
     * measure population. Those of ratio measures always follow their numerator and denominator.
     */
    default boolean alignsObservations() {
        return true;
    }

    /** The CQF set rules: the denominator is within the initial population, and so on. */
    MembershipRules STANDARD = Standard.INSTANCE;

    /** Counts exactly what CQL returned, for measures that do their own set logic, such as HEDIS. */
    MembershipRules NONE = None.INSTANCE;

    // Enums, so that they are still the same objects after being serialized

    enum Standard implements MembershipRules {
        INSTANCE;

        @Override
        public Set<MeasurePopulationType> apply(Set<MeasurePopulationType> raw) {
            var applied = EnumSet.noneOf(MeasurePopulationType.class);
            applied.addAll(raw);
            keepWithin(applied, DENOMINATOR, INITIALPOPULATION);
            keepWithin(applied, NUMERATOR, DENOMINATOR);
            keepWithin(applied, DENOMINATOREXCLUSION, DENOMINATOR);
            if (applied.contains(DENOMINATOREXCLUSION)) {
                applied.remove(NUMERATOR);
            }
            keepWithin(applied, NUMERATOREXCLUSION, NUMERATOR);
            keepWithin(applied, DENOMINATOREXCEPTION, DENOMINATOR);
            if (applied.contains(NUMERATOR)) {
                applied.remove(DENOMINATOREXCEPTION);
            }
            keepWithin(applied, MEASUREPOPULATION, INITIALPOPULATION);
            keepWithin(applied, MEASUREPOPULATIONEXCLUSION, MEASUREPOPULATION);
            return applied;
        }

        private static void keepWithin(
                Set<MeasurePopulationType> applied, MeasurePopulationType population, MeasurePopulationType container) {
            if (!applied.contains(container)) {
                applied.remove(population);
            }
        }
    }

    enum None implements MembershipRules {
        INSTANCE;

        @Override
        public Set<MeasurePopulationType> apply(Set<MeasurePopulationType> raw) {
            return raw;
        }

        @Override
        public boolean alignsObservations() {
            return false;
        }
    }
}
