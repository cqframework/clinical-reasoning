package org.opencds.cqf.fhir.cr.hapi.r4.measure;

import static org.opencds.cqf.fhir.utility.EndpointHelper.getEndpoint;

import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.rest.annotation.IdParam;
import ca.uhn.fhir.rest.annotation.Operation;
import ca.uhn.fhir.rest.annotation.OperationParam;
import ca.uhn.fhir.rest.api.server.RequestDetails;
import ca.uhn.fhir.rest.server.exceptions.InternalErrorException;
import ca.uhn.fhir.rest.server.provider.ProviderConstants;
import java.util.List;
import org.hl7.fhir.exceptions.FHIRException;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Endpoint;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.Parameters;
import org.opencds.cqf.fhir.cr.hapi.common.MeasureServiceFactory;
import org.opencds.cqf.fhir.cr.hapi.common.StringTimePeriodHandler;
import org.opencds.cqf.fhir.cr.measure.MeasureRequest;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEnvironment;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReference;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredReport;
import org.opencds.cqf.fhir.cr.measure.r4.R4MeasureReportBundles;

/**
 * {@code $evaluate-measure} and {@code $evaluate} for FHIR R4. This is where a request comes in, and it only translates:
 * parameters into a {@link MeasureRequest}, and reports into the response. From here, follow
 * {@link org.opencds.cqf.fhir.cr.measure.MeasureService}, which is the same for every FHIR version.
 */
@SuppressWarnings("java:S107")
public class MeasureOperationsProvider {

    private final MeasureServiceFactory<Measure, MeasureReport> measureServiceFactory;
    private final StringTimePeriodHandler stringTimePeriodHandler;
    private final FhirVersionEnum fhirVersion;

    public MeasureOperationsProvider(
            MeasureServiceFactory<Measure, MeasureReport> measureServiceFactory,
            StringTimePeriodHandler stringTimePeriodHandler) {
        this.measureServiceFactory = measureServiceFactory;
        this.stringTimePeriodHandler = stringTimePeriodHandler;
        fhirVersion = FhirVersionEnum.R4;
    }

    /**
     * Implements the <a href=
     * "https://www.hl7.org/fhir/operation-measure-evaluate-measure.html">$evaluate-measure</a>
     * operation found in the
     * <a href="http://www.hl7.org/fhir/clinicalreasoning-module.html">FHIR Clinical
     * Reasoning Module</a>. This implementation aims to be compatible with the CQF
     * IG.
     *
     * @param id             the id of the Measure to evaluate
     * @param periodStart    The start of the reporting period
     * @param periodEnd      The end of the reporting period
     * @param reportType     The type of MeasureReport to generate
     * @param subject        the subject to use for the evaluation
     * @param practitioner   the practitioner to use for the evaluation
     * @param lastReceivedOn the date the results of this measure were last
     *                          received.
     * @param productLine    the productLine (e.g. Medicare, Medicaid, etc) to use
     *                          for the evaluation. This is a non-standard parameter.
     * @param additionalData the data bundle containing additional data
     * @param contentEndpoint     the FHIR {@link Endpoint} Endpoint resource or url to use to access content (i.e. libraries) referenced by the Measure.
     * @param terminologyEndpoint the FHIR {@link Endpoint} Endpoint resource or url to use to access terminology (i.e. valuesets, codesystems, naming systems, concept maps, and membership testing) referenced by the Resource. If no terminology endpoint is supplied, the evaluation will attempt to use the server on which the operation is being performed as the terminology server.
     * @param dataEndpoint        the FHIR {@link Endpoint} Endpoint resource or url to use to access data referenced by retrieve operations in libraries
     *                               referenced by the Measure.
     * @param requestDetails The details (such as tenant) of this request. Usually
     *                          autopopulated HAPI.
     * @return the calculated MeasureReport
     */
    @Operation(name = ProviderConstants.CR_OPERATION_EVALUATE_MEASURE, idempotent = true, type = Measure.class)
    public MeasureReport evaluateMeasure(
            @IdParam IdType id,
            @OperationParam(name = "periodStart") String periodStart,
            @OperationParam(name = "periodEnd") String periodEnd,
            @OperationParam(name = "reportType") String reportType,
            @OperationParam(name = "subject") String subject,
            @OperationParam(name = "practitioner") String practitioner,
            @OperationParam(name = "lastReceivedOn") String lastReceivedOn,
            @OperationParam(name = "productLine") String productLine,
            @OperationParam(name = "additionalData") Bundle additionalData,
            @OperationParam(name = "contentEndpoint") Parameters.ParametersParameterComponent contentEndpoint,
            @OperationParam(name = "terminologyEndpoint") Parameters.ParametersParameterComponent terminologyEndpoint,
            @OperationParam(name = "dataEndpoint") Parameters.ParametersParameterComponent dataEndpoint,
            @OperationParam(name = "parameters") Parameters parameters,
            RequestDetails requestDetails)
            throws InternalErrorException, FHIRException {
        var contentEndpointParam = (Endpoint) getEndpoint(fhirVersion, contentEndpoint);
        var terminologyEndpointParam = (Endpoint) getEndpoint(fhirVersion, terminologyEndpoint);
        var dataEndpointParam = (Endpoint) getEndpoint(fhirVersion, dataEndpoint);
        var environment = new MeasureEnvironment(
                contentEndpointParam, terminologyEndpointParam, dataEndpointParam, additionalData);
        var request = MeasureRequest.forMeasure(new MeasureReference.ById(id))
                .period(
                        stringTimePeriodHandler.getStartZonedDateTime(periodStart, requestDetails),
                        stringTimePeriodHandler.getEndZonedDateTime(periodEnd, requestDetails))
                .reportType(reportType)
                .subject(subject)
                .parameters(parameters)
                .productLine(productLine)
                .build();
        return measureServiceFactory
                .create(requestDetails, environment)
                .evaluateFirst(request)
                .report();
    }

    /**
     * Implements the <a href=
     * "https://hl7.org/fhir/us/davinci-deqm/STU5/OperationDefinition-evaluate.html">$evaluate</a>
     * operation found in the
     * <a href="https://hl7.org/fhir/us/davinci-deqm/STU5/index.html">DEQM IG</a>.
     *
     * @param measureId       the ids of the Measures to evaluate
     * @param measureUrl      the urls of the Measures to evaluate
     * @param measureIdentifier the identifiers of the Measures to evaluate
     * @param measure         the references to the Measures to evaluate
     * @param periodStart     The start of the reporting period
     * @param periodEnd       The end of the reporting period
     * @param reportType      The type of MeasureReport to generate
     * @param subject         the subject to use for the evaluation
     * @param practitioner    the practitioner to use for the evaluation
     * @param lastReceivedOn  the date the results of this measure were last received.
     * @param productLine     the productLine (e.g. Medicare, Medicaid, etc) to use for
     *                          the evaluation. This is a non-standard parameter.
     * @param additionalData      the data bundle containing additional data
     * @param contentEndpoint     the FHIR {@link Endpoint} Endpoint resource or url to use to access content (i.e. libraries) referenced by the Measure.
     * @param terminologyEndpoint the FHIR {@link Endpoint} Endpoint resource or url to use to access terminology (i.e. valuesets, codesystems, naming systems, concept maps, and membership testing) referenced by the Resource. If no terminology endpoint is supplied, the evaluation will attempt to use the server on which the operation is being performed as the terminology server.
     * @param dataEndpoint        the FHIR {@link Endpoint} Endpoint resource or url to use to access data referenced by retrieve operations in libraries
     *                               referenced by the Measure.
     * @param parameters      additional parameters for evaluation
     * @param reporter        The reporter for this evaluation, if applicable.
     * @return a Parameters resource containing a Bundle for each Measure evaluated.
     */
    @Operation(name = ProviderConstants.CR_OPERATION_EVALUATE, idempotent = true, type = Measure.class)
    public Parameters evaluate(
            @OperationParam(name = "measureId") List<IdType> measureId,
            @OperationParam(name = "measureUrl") List<String> measureUrl,
            @OperationParam(name = "measureIdentifier") List<String> measureIdentifier,
            @OperationParam(name = "measure") List<String> measure,
            @OperationParam(name = "periodStart") String periodStart,
            @OperationParam(name = "periodEnd") String periodEnd,
            @OperationParam(name = "reportType") String reportType,
            @OperationParam(name = "subject") String subject,
            @OperationParam(name = "practitioner") String practitioner,
            @OperationParam(name = "lastReceivedOn") String lastReceivedOn,
            @OperationParam(name = "productLine") String productLine,
            @OperationParam(name = "additionalData") Bundle additionalData,
            @OperationParam(name = "contentEndpoint") Parameters.ParametersParameterComponent contentEndpoint,
            @OperationParam(name = "terminologyEndpoint") Parameters.ParametersParameterComponent terminologyEndpoint,
            @OperationParam(name = "dataEndpoint") Parameters.ParametersParameterComponent dataEndpoint,
            @OperationParam(name = "parameters") Parameters parameters,
            @OperationParam(name = "reporter") String reporter,
            RequestDetails requestDetails)
            throws InternalErrorException, FHIRException {
        var contentEndpointParam = (Endpoint) getEndpoint(fhirVersion, contentEndpoint);
        var terminologyEndpointParam = (Endpoint) getEndpoint(fhirVersion, terminologyEndpoint);
        var dataEndpointParam = (Endpoint) getEndpoint(fhirVersion, dataEndpoint);
        var measureRefs = MeasureReference.fromOperationParams(measureId, measureIdentifier, measureUrl);
        var environment = new MeasureEnvironment(
                contentEndpointParam, terminologyEndpointParam, dataEndpointParam, additionalData);
        var request = MeasureRequest.forMeasures(measureRefs)
                .period(
                        stringTimePeriodHandler.getStartZonedDateTime(periodStart, requestDetails),
                        stringTimePeriodHandler.getEndZonedDateTime(periodEnd, requestDetails))
                .reportType(reportType)
                .subject(subject)
                .parameters(parameters)
                .productLine(productLine)
                .reporter(reporter)
                .build();
        var reports = measureServiceFactory.create(requestDetails, environment).evaluate(request).stream()
                .map(ScoredReport::report)
                .toList();
        return R4MeasureReportBundles.bySubject(reports, requestDetails.getFhirServerBase());
    }
}
