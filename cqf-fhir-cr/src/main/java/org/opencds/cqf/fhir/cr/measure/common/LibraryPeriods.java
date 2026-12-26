package org.opencds.cqf.fhir.cr.measure.common;

import static org.opencds.cqf.fhir.cr.measure.constant.MeasureConstants.MEASUREMENT_PERIOD_PARAMETER_NAME;

import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.hl7.elm.r1.IncludeDef;
import org.hl7.elm.r1.Library;
import org.hl7.elm.r1.VersionedIdentifier;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.execution.Libraries;
import org.opencds.cqf.cql.engine.runtime.Interval;

/**
 * The measurement period of each library in a batch, and how to evaluate them with as few changes of
 * parameters as possible. The engine drops what it has cached for a subject whenever a parameter
 * changes, and measures often share libraries.
 * <p>
 * Usually all the periods are the same, and are one parameter. Otherwise each library gets its own, as
 * {@code Library.Measurement Period}, which the engine prefers. All of these can be set at once, unless
 * two measures include the same library and need different periods in it. Only then are they in different
 * groups.
 */
public final class LibraryPeriods {

    /** Libraries that can be evaluated together, with these parameters. */
    public record Group(List<VersionedIdentifier> libraries, Map<String, Object> parameters) {}

    private final CqlEngine engine;
    private final Map<VersionedIdentifier, Object> periods = new LinkedHashMap<>();
    private final Set<VersionedIdentifier> fixed = new HashSet<>();
    private final List<Group> groups;

    /**
     * @param requested null for the default of each library
     * @param libraries of the measures. One that cannot be resolved is left for its evaluation to report,
     *     unless that is so for all of them.
     * @param measureUrls for error messages
     * @param parameters of the request. A period among these is for libraries without a default.
     */
    public LibraryPeriods(
            @Nullable Interval requested,
            CqlEngine engine,
            List<VersionedIdentifier> libraries,
            List<String> measureUrls,
            Map<String, Object> parameters) {
        this.engine = engine;
        RuntimeException unresolved = null;
        for (var library : libraries) {
            Library elm;
            try {
                elm = engine.getEnvironment().resolveLibrary(library);
            } catch (RuntimeException e) {
                unresolved = unresolved == null ? e : unresolved;
                continue;
            }
            Object period =
                    MeasureProcessorTimeUtils.resolveMeasurementPeriod(requested, engine, library, elm, measureUrls);
            periods.put(library, period == null ? parameters.get(MEASUREMENT_PERIOD_PARAMETER_NAME) : period);
            if (!hasPeriodParameter(library)) {
                fixed.add(library);
            }
        }
        if (periods.isEmpty() && unresolved != null) {
            throw unresolved;
        }
        groups = new HashSet<>(periods.values()).size() > 1
                ? separate(libraries, parameters)
                : List.of(together(libraries, parameters));
    }

    /** Every library is in one group. */
    public List<Group> groups() {
        return groups;
    }

    /** What the library is evaluated with, or null if it has no period. */
    @Nullable
    public Object periodOf(VersionedIdentifier library) {
        return periods.get(library);
    }

    /** Whether neither the library nor any that it includes has the parameter, so no request can change its period. */
    public boolean isFixed(VersionedIdentifier library) {
        return fixed.contains(library);
    }

    private boolean hasPeriodParameter(VersionedIdentifier library) {
        try {
            return withIncluded(library, new HashSet<>(), new ArrayList<>()).stream()
                    .anyMatch(each -> Libraries.hasParameterDef(
                            MEASUREMENT_PERIOD_PARAMETER_NAME,
                            engine.getEnvironment().resolveLibrary(each)));
        } catch (RuntimeException e) {
            // An included library is missing, which the evaluation reports
            return true;
        }
    }

    private Group together(List<VersionedIdentifier> libraries, Map<String, Object> parameters) {
        var all = new HashMap<>(parameters);
        periods.values().stream()
                .filter(Objects::nonNull)
                .findFirst()
                .ifPresent(period -> all.put(MEASUREMENT_PERIOD_PARAMETER_NAME, period));
        return new Group(List.copyOf(libraries), all);
    }

    private List<Group> separate(List<VersionedIdentifier> libraries, Map<String, Object> parameters) {
        var separated = new ArrayList<Group>();
        for (var library : libraries) {
            var needed = periods.containsKey(library) ? parametersOf(library) : Map.<String, Object>of();
            var group = separated.stream()
                    .filter(candidate -> isCompatible(candidate.parameters(), needed))
                    .findFirst()
                    .orElseGet(() -> {
                        var added = new Group(new ArrayList<>(), new HashMap<>(parameters));
                        separated.add(added);
                        return added;
                    });
            group.libraries().add(library);
            group.parameters().putAll(needed);
        }
        return separated;
    }

    private static boolean isCompatible(Map<String, Object> parameters, Map<String, Object> needed) {
        return needed.entrySet().stream()
                .allMatch(entry -> !parameters.containsKey(entry.getKey())
                        || Objects.equals(parameters.get(entry.getKey()), entry.getValue()));
    }

    /**
     * The period for the library and all it includes, by qualified name. Null is a value here, because
     * the engine keeps parameters that a later evaluation doesn't mention.
     */
    private Map<String, Object> parametersOf(VersionedIdentifier library) {
        var period = periods.get(library);
        var parameters = new HashMap<String, Object>();
        for (var each : withIncluded(library, new HashSet<>(), new ArrayList<>())) {
            var elm = engine.getEnvironment().resolveLibrary(each);
            if (Libraries.hasParameterDef(MEASUREMENT_PERIOD_PARAMETER_NAME, elm)) {
                // Without one from the measure's library, an included library uses its own default
                parameters.put(
                        elm.getIdentifier().getId() + "." + MEASUREMENT_PERIOD_PARAMETER_NAME,
                        period == null
                                ? engine.resolveParameterDefault(each, MEASUREMENT_PERIOD_PARAMETER_NAME)
                                : period);
            }
        }
        return parameters;
    }

    private List<VersionedIdentifier> withIncluded(
            VersionedIdentifier library, Set<String> seen, List<VersionedIdentifier> found) {
        if (seen.add(library.getSystem() + "|" + library.getId() + "|" + library.getVersion())) {
            found.add(library);
            var includes = engine.getEnvironment().resolveLibrary(library).getIncludes();
            if (includes != null) {
                for (IncludeDef included : includes.getDef()) {
                    withIncluded(Libraries.toVersionedIdentifier(included), seen, found);
                }
            }
        }
        return found;
    }
}
