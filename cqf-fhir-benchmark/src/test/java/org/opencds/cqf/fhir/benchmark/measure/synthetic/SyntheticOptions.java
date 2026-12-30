package org.opencds.cqf.fhir.benchmark.measure.synthetic;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.fhir.cql.EvaluationSettings;
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveSettings.SEARCH_FILTER_MODE;
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveSettings.TERMINOLOGY_FILTER_MODE;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.helper.DateHelper;

/** Evaluation options and measurement period shared by the synthetic measure benchmarks. */
public final class SyntheticOptions {

    public static final ZonedDateTime PERIOD_START = ZonedDateTime.of(2024, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    public static final ZonedDateTime PERIOD_END = ZonedDateTime.of(2024, 12, 31, 23, 59, 59, 0, ZoneOffset.UTC);

    private SyntheticOptions() {}

    /**
     * Options whose model, library and value set caches start empty and are then kept, so compilation
     * is paid during warmup and is not part of the measurement.
     */
    public static MeasureEvaluationOptions create() {
        var settings = EvaluationSettings.getDefault();
        settings.getRetrieveSettings()
                .setSearchParameterMode(SEARCH_FILTER_MODE.FILTER_IN_MEMORY)
                .setTerminologyParameterMode(TERMINOLOGY_FILTER_MODE.FILTER_IN_MEMORY);

        var options = MeasureEvaluationOptions.defaultOptions();
        options.setEvaluationSettings(settings);
        options.setEnsureSearchParameters(false);
        return options;
    }

    public static Interval period() {
        return DateHelper.buildMeasurementPeriodInterval(PERIOD_START, PERIOD_END);
    }
}
