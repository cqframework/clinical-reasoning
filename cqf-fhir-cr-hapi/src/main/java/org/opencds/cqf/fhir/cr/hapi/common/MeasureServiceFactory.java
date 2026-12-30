package org.opencds.cqf.fhir.cr.hapi.common;

import ca.uhn.fhir.rest.api.server.RequestDetails;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEnvironment;

/**
 * Creates the service that evaluates measures for a request.
 *
 * @param <M> the {@code Measure} of the server's FHIR version
 * @param <R> the {@code MeasureReport} of the server's FHIR version
 */
@FunctionalInterface
public interface MeasureServiceFactory<M extends IBaseResource, R extends IBaseResource> {
    MeasureService<M, R> create(RequestDetails requestDetails, MeasureEnvironment environment);
}
