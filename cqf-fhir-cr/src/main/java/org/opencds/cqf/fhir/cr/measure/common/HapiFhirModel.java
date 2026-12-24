package org.opencds.cqf.fhir.cr.measure.common;

import ca.uhn.fhir.context.FhirContext;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.opencds.cqf.cql.engine.runtime.ClassInstance;
import org.opencds.cqf.fhir.cql.ClassInstanceHelper;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cql.engine.parameters.CqlFhirParametersConverter;

/** What HAPI FHIR knows about a FHIR version, for the pipeline, which doesn't use HAPI FHIR itself. */
public final class HapiFhirModel implements FhirModel {

    private final FhirContext fhirContext;
    private final CqlFhirParametersConverter converter;

    public HapiFhirModel(FhirContext fhirContext) {
        this.fhirContext = fhirContext;
        this.converter = Engines.getCqlFhirParametersConverter(fhirContext);
    }

    @Override
    public boolean isResource(ClassInstance value) {
        return ClassInstanceHelper.isFhirResource(fhirContext.getVersion().getVersion(), value);
    }

    @Override
    public String toJson(ClassInstance resource) {
        return fhirContext.newJsonParser().encodeResourceToString((IBaseResource) converter.toFhirValue(resource));
    }
}
