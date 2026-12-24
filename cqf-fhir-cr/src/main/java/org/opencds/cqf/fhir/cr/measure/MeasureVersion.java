package org.opencds.cqf.fhir.cr.measure;

import ca.uhn.fhir.repository.IRepository;
import jakarta.annotation.Nullable;
import java.util.List;
import org.hl7.fhir.instance.model.api.IBase;
import org.hl7.fhir.instance.model.api.IBaseParameters;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReference;
import org.opencds.cqf.fhir.cr.measure.common.MeasureReportBuilder;
import org.opencds.cqf.fhir.cr.measure.common.PopulationBasisValidator;
import org.opencds.cqf.fhir.cr.measure.common.SubjectProvider;
import org.opencds.cqf.fhir.cr.measure.pipeline.EvidenceEncoder;

/**
 * All that measure evaluation needs to know about a FHIR version: how to read its measures, and how to
 * write its reports. To support another version, implement this. What happens in between is the same for
 * every version, so it belongs in {@link MeasureService} or the pipeline.
 *
 * @param <M> the version's {@code Measure}
 * @param <R> the version's {@code MeasureReport}
 */
public interface MeasureVersion<M extends IBaseResource, R extends IBaseResource> {

    // The way in

    /** @return the measures without repetitions, in the order in which they are referenced */
    List<M> read(List<MeasureReference> references, IRepository repository);

    /** Checks the measures, and describes them independently of the version. */
    List<MeasureDef> define(List<M> measures);

    /** The name that CQL knows the measure's library by. */
    String libraryName(M measure, IRepository repository);

    /**
     * @param reportType a code of the version, or null for the default
     * @param members who the request is about, or null for everybody
     */
    MeasureEvalType evalType(@Nullable String reportType, @Nullable String members);

    /** Finds the subjects that a request is about. */
    SubjectProvider subjectProvider(SubjectProviderOptions options);

    /** The request's parameters for CQL, in their order. */
    List<Parameter> parameters(IBaseParameters parameters);

    /** @param value a resource or element of the version */
    record Parameter(String name, @Nullable IBase value) {}

    // What the pipeline asks about CQL values of the version

    PopulationBasisValidator populationBasisValidator();

    EvidenceEncoder evidenceEncoder();

    // The way out

    MeasureReportBuilder<M, R> reportBuilder();

    /** Adds what comes from the request and not from the evaluation. */
    void complete(R report, MeasureRequest request);

    /** Finds reports by their supplemental data. */
    IBaseResource supplementalDataSearchParameter();
}
