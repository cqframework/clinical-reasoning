package org.opencds.cqf.fhir.cr.measure.pipeline;

import static org.opencds.cqf.fhir.cr.measure.common.ContinuousVariableObservationAggregateMethod.MEDIAN;

import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.opencds.cqf.fhir.cr.measure.common.ContinuousVariableObservationAggregateMethod;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoreCalculator;
import org.opencds.cqf.fhir.cr.measure.common.QuantityDef;
import org.opencds.cqf.fhir.cr.measure.pipeline.MeasureResult.ObservedValue;

/**
 * Running totals of an observation, enough for its aggregate method. Only a median needs the values
 * themselves. Sums are exact, so the order in which values are added does not matter.
 */
final class ObservationTotals implements Serializable {

    @Nullable
    private final ContinuousVariableObservationAggregateMethod method;

    private boolean anyPresent = false;
    private int count = 0;
    private BigDecimal sum = BigDecimal.ZERO;
    private BigDecimal min;
    private BigDecimal max;
    private final List<BigDecimal> values = new ArrayList<>();

    ObservationTotals(@Nullable ContinuousVariableObservationAggregateMethod method) {
        this.method = method;
    }

    void add(ObservedValue observed) {
        anyPresent |= observed.present();
        if (observed.value() == null) {
            return;
        }
        var value = BigDecimal.valueOf(observed.value());
        count++;
        sum = sum.add(value);
        min = min == null ? value : min.min(value);
        max = max == null ? value : max.max(value);
        if (method == MEDIAN) {
            values.add(value);
        }
    }

    void merge(ObservationTotals other) {
        anyPresent |= other.anyPresent;
        if (other.count == 0) {
            return;
        }
        count += other.count;
        sum = sum.add(other.sum);
        min = min == null ? other.min : min.min(other.min);
        max = max == null ? other.max : max.max(other.max);
        values.addAll(other.values);
    }

    /** The same result as {@link MeasureScoreCalculator#aggregateContinuousVariable} over all the values. */
    @Nullable
    QuantityDef aggregate() {
        if (!anyPresent) {
            return null;
        }
        if (count == 0) {
            return QuantityDef.fromBigDecimal(BigDecimal.ZERO);
        }
        if (method == null) {
            throw new IllegalStateException("The observation has no aggregate method");
        }
        return QuantityDef.fromBigDecimal(
                switch (method) {
                    case COUNT -> BigDecimal.valueOf(count);
                    case SUM -> sum;
                    case MIN -> min;
                    case MAX -> max;
                    case AVG -> sum.divide(BigDecimal.valueOf(count), MeasureScoreCalculator.DIVISION_PRECISION);
                    // The calculator reports a missing method
                    case MEDIAN, N_A ->
                        MeasureScoreCalculator.aggregateContinuousVariableBigDecimal(
                                method == MEDIAN ? values : List.of(sum), method);
                });
    }
}
