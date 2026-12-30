package org.opencds.cqf.fhir.cr.measure.pipeline;

/**
 * A report in the terms of a FHIR version, and what it was made from.
 *
 * @param <R> the {@code MeasureReport} of the FHIR version
 */
public record ScoredReport<R>(ScoredMeasure measure, R report) {}
