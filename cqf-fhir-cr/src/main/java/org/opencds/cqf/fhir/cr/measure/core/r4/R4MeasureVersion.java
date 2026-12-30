package org.opencds.cqf.fhir.cr.measure.core.r4;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.repository.IRepository;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.rest.server.exceptions.ResourceNotFoundException;
import com.google.common.base.Strings;
import jakarta.annotation.Nullable;
import java.util.List;
import java.util.UUID;
import org.hl7.fhir.instance.model.api.IBaseParameters;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.SearchParameter;
import org.opencds.cqf.fhir.cql.VersionedIdentifiers;
import org.opencds.cqf.fhir.cr.measure.MeasureRequest;
import org.opencds.cqf.fhir.cr.measure.MeasureVersion;
import org.opencds.cqf.fhir.cr.measure.SubjectProviderOptions;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReference;
import org.opencds.cqf.fhir.cr.measure.common.SubjectProvider;
import org.opencds.cqf.fhir.cr.measure.core.BaseHapiFhirModel;
import org.opencds.cqf.fhir.cr.measure.core.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.core.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.core.MeasureReportBuilder;
import org.opencds.cqf.fhir.cr.measure.core.SupportingEvidenceDef;
import org.opencds.cqf.fhir.cr.measure.core.r4.utils.R4MeasureServiceUtils;
import org.opencds.cqf.fhir.cr.measure.r4.R4RepositorySubjectProvider;
import org.opencds.cqf.fhir.utility.Ids;
import org.opencds.cqf.fhir.utility.search.Searches;

/** Measures and reports of FHIR R4. */
@SuppressWarnings("UnstableApiUsage")
public final class R4MeasureVersion implements MeasureVersion<Measure, MeasureReport> {

    private static final BaseHapiFhirModel MODEL = new BaseHapiFhirModel(FhirContext.forR4Cached()) {
        @Override
        public boolean hasPopulationBasis() {
            return true;
        }

        @Nullable
        @Override
        public String encodeEvidence(SupportingEvidenceDef evidence, @Nullable Object result) {
            return R4SupportingEvidenceExtension.encode(evidence, result);
        }
    };

    @Override
    public List<Measure> read(List<MeasureReference> references, IRepository repository) {
        return new R4MeasureServiceUtils(repository).getMeasures(references);
    }

    @Override
    public List<MeasureDef> define(List<Measure> measures) {
        measures.forEach(R4MeasureVersion::checkLibrary);
        R4MeasureDefBuilder.triggerFirstPassValidation(measures);
        return measures.stream()
                .map(measure -> new R4MeasureDefBuilder().build(measure))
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
        var url = measure.getLibrary().get(0).asStringValue();
        var found = repository.search(Bundle.class, Library.class, Searches.byCanonical(url), null);
        if (found.getEntry().isEmpty()) {
            throw new ResourceNotFoundException("Unable to find Library with url: %s".formatted(url));
        }
        return VersionedIdentifiers.forUrl(url).getId();
    }

    @Override
    public MeasureEvalType evalType(@Nullable String reportType, @Nullable String members) {
        return R4MeasureServiceUtils.getMeasureEvalType(reportType, members);
    }

    @Override
    public SubjectProvider subjectProvider(SubjectProviderOptions options) {
        return new R4RepositorySubjectProvider(options);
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
        return new R4MeasureReportBuilder();
    }

    @Override
    public void complete(MeasureReport report, MeasureRequest request) {
        if (report.getType() == MeasureReport.MeasureReportType.INDIVIDUAL) {
            R4MeasureServiceUtils.addProductLineExtension(report, request.productLine());
        } else {
            R4MeasureServiceUtils.addSubjectReference(report, null, request.subject());
        }
        if (!Strings.isNullOrEmpty(request.reporter())) {
            report.setReporter(
                    R4MeasureServiceUtils.getReporter(request.reporter()).orElse(null));
        }
        if (Strings.isNullOrEmpty(report.getId())) {
            IIdType id = Ids.newId(MeasureReport.class, UUID.randomUUID().toString());
            report.setId(id);
        }
    }

    @Override
    public SearchParameter supplementalDataSearchParameter() {
        return R4MeasureServiceUtils.SUPPLEMENTAL_DATA_SEARCHPARAMETER;
    }
}
