package org.opencds.cqf.fhir.cr.hapi.common;

import static org.opencds.cqf.fhir.cr.hapi.common.CanonicalHelper.getCanonicalType;
import static org.opencds.cqf.fhir.cr.hapi.common.CanonicalHelper.newCanonicalType;
import static org.opencds.cqf.fhir.cr.hapi.common.IdHelper.getIdType;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.hl7.fhir.instance.model.api.IBaseDatatype;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.instance.model.api.IPrimitiveType;
import org.opencds.cqf.fhir.cr.common.DataRequirementsAggregator;
import org.opencds.cqf.fhir.utility.monad.Either3;
import org.opencds.cqf.fhir.utility.monad.Eithers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Type-level {@code $data-requirements} for the CRMI 3.0.0 operation, where {@code url} is 0..*.
 *
 * <p>Before, {@code url} was 0..1, and HAPI bound only the first value when a request repeated it.
 * To keep every request that worked then working the same way:
 *
 * <ul>
 *   <li>a request with at most one {@code url} is handled exactly as before: {@code id},
 *       {@code canonical}, {@code url} and {@code version} select one artifact;
 *   <li>a request with several {@code url} values and an {@code id}, {@code canonical} or
 *       {@code version} is also handled as before, with the first {@code url} only, and a warning
 *       is logged. Those parameters select a single artifact; to name several versioned artifacts,
 *       put each version in its url ({@code url|version});
 *   <li>a request with several {@code url} values and none of those parameters returns the
 *       aggregate data requirements of all of them (see {@link DataRequirementsAggregator}). Before,
 *       it returned those of the first url only: this is the one change of behavior, and it is the
 *       one CRMI 3.0.0 specifies.
 * </ul>
 */
public final class DataRequirementsHelper {
    private static final Logger logger = LoggerFactory.getLogger(DataRequirementsHelper.class);

    private DataRequirementsHelper() {}

    /**
     * @param dataRequirements the data requirements of one artifact, as the type's processor computes
     *     them
     */
    public static IBaseResource typeLevel(
            FhirVersionEnum fhirVersion,
            String resourceType,
            IBaseDatatype id,
            IPrimitiveType<String> canonical,
            List<? extends IPrimitiveType<String>> url,
            IPrimitiveType<String> version,
            Function<Either3<IPrimitiveType<String>, IIdType, IBaseResource>, IBaseResource> dataRequirements) {
        var urls = url == null
                ? List.<String>of()
                : url.stream()
                        .filter(Objects::nonNull)
                        .map(IPrimitiveType::getValue)
                        .filter(Objects::nonNull)
                        .toList();

        var selectsOneArtifact = hasValue(id) || hasValue(canonical) || hasValue(version);
        if (urls.size() <= 1 || selectsOneArtifact) {
            if (urls.size() > 1) {
                logger.warn(
                        "$data-requirements on {}: id, canonical or version select a single artifact, so only the"
                                + " first of {} urls is used. Give each version in its url (url|version) to get"
                                + " the aggregate data requirements of several artifacts.",
                        resourceType,
                        urls.size());
            }
            // The single-artifact request, as before: HAPI bound the first url
            var single = url == null || url.isEmpty() ? null : url.get(0);
            return dataRequirements.apply(Eithers.<IPrimitiveType<String>, IIdType, IBaseResource>for3(
                    getCanonicalType(fhirVersion, canonical, single, version),
                    getIdType(fhirVersion, resourceType, id),
                    null));
        }

        var results = urls.stream()
                .map(u -> dataRequirements.apply(Eithers.<IPrimitiveType<String>, IIdType, IBaseResource>forLeft3(
                        newCanonicalType(fhirVersion, u))))
                .toList();
        return DataRequirementsAggregator.aggregate(FhirContext.forCached(fhirVersion), results);
    }

    private static boolean hasValue(IBaseDatatype value) {
        return value instanceof IPrimitiveType<?> p ? p.getValue() != null : value != null;
    }
}
