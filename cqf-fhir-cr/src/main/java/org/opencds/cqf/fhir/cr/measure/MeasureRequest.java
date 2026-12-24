package org.opencds.cqf.fhir.cr.measure;

import jakarta.annotation.Nullable;
import java.time.ZonedDateTime;
import java.util.List;
import org.apache.commons.lang3.StringUtils;
import org.hl7.fhir.instance.model.api.IBaseParameters;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePeriodValidator;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReference;
import org.opencds.cqf.fhir.cr.measure.helper.DateHelper;

/**
 * What an operation asks for, whatever its FHIR version. A single measure is a list of one.
 *
 * @param period null for the default of the CQL
 * @param reportType a code of the FHIR version, or null for its default
 * @param subject a reference to a subject, or to something that stands for several, such as a
 *     {@code Group}, or null for everybody
 * @param practitioner whose patients to evaluate instead of the subject, or null
 * @param parameters those for CQL
 * @param reporter a reference that reports name as their reporter, or null
 */
public record MeasureRequest(
        List<MeasureReference> measures,
        @Nullable Interval period,
        @Nullable String reportType,
        @Nullable String subject,
        @Nullable String practitioner,
        @Nullable IBaseParameters parameters,
        @Nullable String productLine,
        @Nullable String reporter) {

    public MeasureRequest {
        measures = List.copyOf(measures);
    }

    /** Who to evaluate, or null for everybody. */
    @Nullable
    public String members() {
        if (StringUtils.isBlank(practitioner)) {
            return subject;
        }
        return practitioner.contains("/") ? practitioner : "Practitioner/" + practitioner;
    }

    public static Builder forMeasure(MeasureReference measure) {
        return new Builder(List.of(measure));
    }

    public static Builder forMeasures(List<MeasureReference> measures) {
        return new Builder(measures);
    }

    /** Whatever is not set is null. */
    public static final class Builder {
        private final List<MeasureReference> measures;
        private Interval period;
        private String reportType;
        private String subject;
        private String practitioner;
        private IBaseParameters parameters;
        private String productLine;
        private String reporter;

        private Builder(List<MeasureReference> measures) {
            this.measures = measures;
        }

        public Builder period(@Nullable Interval period) {
            this.period = period;
            return this;
        }

        /** Both or neither can be null, and the start has to be before the end. */
        public Builder period(@Nullable ZonedDateTime start, @Nullable ZonedDateTime end) {
            new MeasurePeriodValidator().validatePeriodStartAndEnd(start, end);
            return period(start == null ? null : DateHelper.buildMeasurementPeriodInterval(start, end));
        }

        public Builder reportType(@Nullable String reportType) {
            this.reportType = reportType;
            return this;
        }

        public Builder subject(@Nullable String subject) {
            this.subject = subject;
            return this;
        }

        public Builder practitioner(@Nullable String practitioner) {
            this.practitioner = practitioner;
            return this;
        }

        public Builder parameters(@Nullable IBaseParameters parameters) {
            this.parameters = parameters;
            return this;
        }

        public Builder productLine(@Nullable String productLine) {
            this.productLine = productLine;
            return this;
        }

        public Builder reporter(@Nullable String reporter) {
            this.reporter = reporter;
            return this;
        }

        public MeasureRequest build() {
            return new MeasureRequest(
                    measures, period, reportType, subject, practitioner, parameters, productLine, reporter);
        }
    }
}
