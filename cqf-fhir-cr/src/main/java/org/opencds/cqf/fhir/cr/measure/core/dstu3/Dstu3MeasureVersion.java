package org.opencds.cqf.fhir.cr.measure.core.dstu3;

import static org.opencds.cqf.fhir.cr.measure.constant.MeasureReportConstants.COUNTRY_CODING_SYSTEM_CODE;
import static org.opencds.cqf.fhir.cr.measure.constant.MeasureReportConstants.MEASUREREPORT_MEASURE_SUPPLEMENTALDATA_EXTENSION;
import static org.opencds.cqf.fhir.cr.measure.constant.MeasureReportConstants.MEASUREREPORT_PRODUCT_LINE_EXT_URL;
import static org.opencds.cqf.fhir.cr.measure.constant.MeasureReportConstants.MEASUREREPORT_SUPPLEMENTALDATA_SEARCHPARAMETER_DEFINITION_DATE;
import static org.opencds.cqf.fhir.cr.measure.constant.MeasureReportConstants.MEASUREREPORT_SUPPLEMENTALDATA_SEARCHPARAMETER_URL;
import static org.opencds.cqf.fhir.cr.measure.constant.MeasureReportConstants.MEASUREREPORT_SUPPLEMENTALDATA_SEARCHPARAMETER_VERSION;
import static org.opencds.cqf.fhir.cr.measure.constant.MeasureReportConstants.US_COUNTRY_CODE;
import static org.opencds.cqf.fhir.cr.measure.constant.MeasureReportConstants.US_COUNTRY_DISPLAY;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.repository.IRepository;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.util.Collections;
import java.util.List;
import org.hl7.fhir.dstu3.model.CodeableConcept;
import org.hl7.fhir.dstu3.model.Coding;
import org.hl7.fhir.dstu3.model.ContactDetail;
import org.hl7.fhir.dstu3.model.ContactPoint;
import org.hl7.fhir.dstu3.model.Enumerations;
import org.hl7.fhir.dstu3.model.Library;
import org.hl7.fhir.dstu3.model.Measure;
import org.hl7.fhir.dstu3.model.MeasureReport;
import org.hl7.fhir.dstu3.model.Parameters;
import org.hl7.fhir.dstu3.model.SearchParameter;
import org.hl7.fhir.dstu3.model.StringType;
import org.hl7.fhir.instance.model.api.IBaseParameters;
import org.opencds.cqf.fhir.cr.measure.MeasureRequest;
import org.opencds.cqf.fhir.cr.measure.MeasureVersion;
import org.opencds.cqf.fhir.cr.measure.SubjectProviderOptions;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReference;
import org.opencds.cqf.fhir.cr.measure.common.SubjectProvider;
import org.opencds.cqf.fhir.cr.measure.core.BaseHapiFhirModel;
import org.opencds.cqf.fhir.cr.measure.core.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.core.MeasureReportBuilder;
import org.opencds.cqf.fhir.cr.measure.core.MeasureRequests;
import org.opencds.cqf.fhir.cr.measure.core.SupportingEvidenceDef;
import org.opencds.cqf.fhir.cr.measure.dstu3.Dstu3RepositorySubjectProvider;

/** Measures and reports of FHIR DSTU3. */
@SuppressWarnings("UnstableApiUsage")
public final class Dstu3MeasureVersion implements MeasureVersion<Measure, MeasureReport> {

    private static final BaseHapiFhirModel MODEL = new BaseHapiFhirModel(FhirContext.forDstu3Cached()) {
        /** Every measure is about patients, and there are no rules for what a stratifier returns. */
        @Override
        public boolean hasPopulationBasis() {
            return false;
        }

        @Nullable
        @Override
        public String encodeEvidence(SupportingEvidenceDef evidence, @Nullable Object result) {
            return null;
        }
    };

    public static final List<ContactDetail> CQI_CONTACT_DETAIL = Collections.singletonList(new ContactDetail()
            .addTelecom(new ContactPoint()
                    .setSystem(ContactPoint.ContactPointSystem.URL)
                    .setValue("http://www.hl7.org/Special/committees/cqi/index.cfm")));

    public static final List<CodeableConcept> US_JURISDICTION_CODING = Collections.singletonList(new CodeableConcept()
            .addCoding(new Coding(COUNTRY_CODING_SYSTEM_CODE, US_COUNTRY_CODE, US_COUNTRY_DISPLAY)));

    public static final SearchParameter SUPPLEMENTAL_DATA_SEARCHPARAMETER = (SearchParameter) new SearchParameter()
            .setUrl(MEASUREREPORT_SUPPLEMENTALDATA_SEARCHPARAMETER_URL)
            .setVersion(MEASUREREPORT_SUPPLEMENTALDATA_SEARCHPARAMETER_VERSION)
            .setName("DEQMMeasureReportSupplementalData")
            .setStatus(Enumerations.PublicationStatus.ACTIVE)
            .setDate(MEASUREREPORT_SUPPLEMENTALDATA_SEARCHPARAMETER_DEFINITION_DATE)
            .setPublisher("HL7 International - Clinical Quality Information Work Group")
            .setContact(CQI_CONTACT_DETAIL)
            .setDescription(
                    "Returns resources (supplemental data) from references on extensions on the MeasureReport with urls matching %s."
                            .formatted(MEASUREREPORT_MEASURE_SUPPLEMENTALDATA_EXTENSION))
            .setJurisdiction(US_JURISDICTION_CODING)
            .addBase("MeasureReport")
            .setCode("supplemental-data")
            .setType(Enumerations.SearchParamType.REFERENCE)
            .setExpression(
                    "MeasureReport.extension('%s').value".formatted(MEASUREREPORT_MEASURE_SUPPLEMENTALDATA_EXTENSION))
            .setXpath("f:MeasureReport/f:extension[@url='%s'].value"
                    .formatted(MEASUREREPORT_MEASURE_SUPPLEMENTALDATA_EXTENSION))
            .setXpathUsage(SearchParameter.XPathUsageType.NORMAL)
            .setTitle("Supplemental Data")
            .setId("deqm-measurereport-supplemental-data");

    @Override
    public List<Measure> read(List<MeasureReference> references, IRepository repository) {
        return references.stream()
                .distinct()
                .map(reference -> {
                    if (reference instanceof MeasureReference.ById byId) {
                        return repository.read(Measure.class, byId.id());
                    }
                    throw new InvalidRequestException(
                            "DSTU3 measures can only be requested by id: %s".formatted(reference.display()));
                })
                .toList();
    }

    @Override
    public List<MeasureDef> define(List<Measure> measures) {
        measures.forEach(Dstu3MeasureVersion::checkLibrary);
        return measures.stream()
                .map(measure -> new Dstu3MeasureDefBuilder().build(measure))
                .toList();
    }

    private static void checkLibrary(Measure measure) {
        if (!measure.hasLibrary()) {
            throw new InvalidRequestException(
                    "Measure %s does not have a primary library specified".formatted(measure.getUrl()));
        }
    }

    @Override
    public String libraryName(Measure measure, IRepository repository) {
        var reference = measure.getLibrary().get(0);
        return repository.read(Library.class, reference.getReferenceElement()).getName();
    }

    /** DSTU3 speaks of patients. It accepts the codes for subjects too. */
    @Override
    public MeasureEvalType evalType(@Nullable String reportType, @Nullable String members) {
        var evalType = MeasureRequests.evalType(reportType, Collections.singletonList(members));
        return switch (evalType) {
            case SUBJECT, PATIENT -> MeasureEvalType.PATIENT;
            case SUBJECTLIST, PATIENTLIST -> MeasureEvalType.PATIENTLIST;
            case POPULATION -> MeasureEvalType.POPULATION;
        };
    }

    @Override
    public SubjectProvider subjectProvider(SubjectProviderOptions options) {
        return new Dstu3RepositorySubjectProvider();
    }

    @Override
    public List<Parameter> parameters(IBaseParameters parameters) {
        return ((Parameters) parameters)
                .getParameter().stream()
                        .map(parameter -> new Parameter(
                                parameter.getName(),
                                parameter.hasResource() ? parameter.getResource() : parameter.getValue()))
                        .toList();
    }

    @Override
    public BaseHapiFhirModel model() {
        return MODEL;
    }

    @Override
    public MeasureReportBuilder<Measure, MeasureReport> reportBuilder() {
        return new Dstu3MeasureReportBuilder();
    }

    @Override
    public void complete(MeasureReport report, MeasureRequest request) {
        if (request.productLine() != null) {
            report.addExtension()
                    .setUrl(MEASUREREPORT_PRODUCT_LINE_EXT_URL)
                    .setValue(new StringType(request.productLine()));
        }
    }

    @Override
    public SearchParameter supplementalDataSearchParameter() {
        return SUPPLEMENTAL_DATA_SEARCHPARAMETER;
    }
}
