package org.opencds.cqf.fhir.cr.measure.common;

import ca.uhn.fhir.context.FhirContext;
import jakarta.annotation.Nonnull;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Exclusively responsible for calling CQL evaluation and collating the results among multiple
 * measure defs in a FHIR version agnostic way.
 */
public class MeasureEvaluationResultHandler {

    private static final Logger logger = LoggerFactory.getLogger(MeasureEvaluationResultHandler.class);

    private static final String EXCEPTION_FOR_SUBJECT_ID_MESSAGE_TEMPLATE = "Exception for subjectId: %s, Message: %s";
    private static final int SUBJECT_LOG_INTERVAL = 50;

    private final MeasureEvaluationOptions measureEvaluationOptions;
    private final MeasureEvaluator measureEvaluator;
    private final MeasureReportDefScorer measureReportDefScorer = new MeasureReportDefScorer();

    public MeasureEvaluationResultHandler(
            MeasureEvaluationOptions measureEvaluationOptions, PopulationBasisValidator populationBasisValidator) {
        this.measureEvaluationOptions = measureEvaluationOptions;
        this.measureEvaluator = new MeasureEvaluator(populationBasisValidator);
    }

    /**
     * Method that consumes pre-generated CQL results into Measure defined fields that reference
     * associated CQL expressions This is meant to be called by CQL CLI.
     *
     * @param fhirContext           FHIR context for FHIR version
     * @param evalResultsPerSubject criteria expression evalResultsPerSubject
     * @param measureDef            Measure defined objects
     * @param measureEvalType       the type of evaluation algorithm to apply to Criteria results
     */
    public void processResults(
            FhirContext fhirContext,
            Map<String, CqlEvaluationResult> evalResultsPerSubject,
            MeasureDef measureDef,
            @Nonnull MeasureEvalType measureEvalType) {

        // Populate MeasureDef using MeasureEvaluator
        for (var entry : evalResultsPerSubject.entrySet()) {
            // subject
            String subjectId = entry.getKey();
            var sub = MeasureSession.getSubjectTypeAndId(subjectId);
            var subjectIdPart = sub.getRight();
            var subjectTypePart = sub.getLeft();
            var evalResult = entry.getValue();
            try {
                // populate CQL results into MeasureDef
                measureEvaluator.evaluate(
                        measureDef,
                        measureEvalType,
                        subjectTypePart,
                        subjectIdPart,
                        evalResult,
                        measureEvaluationOptions.getApplyScoringSetMembership());
            } catch (Exception e) {
                // Catch Exceptions from evaluation per subject, but allow rest of subjects to be processed (if
                // applicable)
                var error = EXCEPTION_FOR_SUBJECT_ID_MESSAGE_TEMPLATE.formatted(subjectId, e.getMessage());
                // Capture error for MeasureReportBuilder
                measureDef.addError(error);
                logger.error(error, e);
            }
        }

        EvaluatedExpressionCollector.collect(
                measureDef,
                evalResultsPerSubject,
                measureEvalType,
                measureEvaluationOptions.getSupportingEvidenceMode(),
                fhirContext.getVersion().getVersion());

        MeasureMultiSubjectEvaluator.postEvaluationMultiSubject(fhirContext, measureDef);

        // Score all groups and stratifiers using version-agnostic scorer
        // Populates scores in MeasureDef before builders run
        // Note: Scoring is always performed, independent of applyScoring flag
        // (applyScoring controls set membership filtering, not numeric scoring)
        logger.debug("Scoring MeasureDef using MeasureReportDefScorer for measure: {}", measureDef.url());
        measureReportDefScorer.score(measureDef.url(), measureDef);
    }

    /**
     * method used to execute generate CQL results via Library $evaluate, $evaluate-measure, etc.
     * To evaluate subjects in several calls, keep a {@link MeasureSession} instead.
     *
     * @param subjectIds subjects to generate results for
     * @param zonedMeasurementPeriod offset defined measurement period for evaluation
     * @param context cql engine context
     * @param multiLibraryIdMeasureEngineDetails container for engine, library and measure IDs
     * @return CQL results for Library defined in the Measure resource
     */
    public static CompositeEvaluationResultsPerMeasure getEvaluationResults(
            List<String> subjectIds,
            ZonedDateTime zonedMeasurementPeriod,
            CqlEngine context,
            MultiLibraryIdMeasureEngineDetails multiLibraryIdMeasureEngineDetails,
            Map<String, Object> parametersMap) {

        // The caller has not said whether set membership will be applied, so evaluate functions for every item
        return new MeasureSession(
                        context, multiLibraryIdMeasureEngineDetails, zonedMeasurementPeriod, parametersMap, false)
                .evaluate(subjectIds);
    }
}
