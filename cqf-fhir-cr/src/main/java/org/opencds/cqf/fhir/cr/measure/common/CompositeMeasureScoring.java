package org.opencds.cqf.fhir.cr.measure.common;

import java.util.HashMap;
import java.util.Map;

/**
 * The composite scoring method of a composite measure, as defined by the FHIR CQM IG
 * (see the {@code composite-measure-scoring} code system). This is distinct from
 * {@link MeasureScoring}: a composite measure has {@code MeasureScoring.COMPOSITE} as its measure
 * scoring, and a {@code CompositeMeasureScoring} describing how the component measures are combined.
 *
 * <ul>
 *   <li>{@link #ALL_OR_NOTHING}, {@link #OPPORTUNITY}, {@link #LINEAR} are individual-based: they
 *       combine the per-subject population membership of the component measures.</li>
 *   <li>{@link #WEIGHTED} is component-based: it combines the summary scores of the component
 *       measures (also called component-level linear combination scoring when all weights are 1).</li>
 * </ul>
 */
public enum CompositeMeasureScoring {
    ALL_OR_NOTHING("all-or-nothing", "All-or-nothing"),
    OPPORTUNITY("opportunity", "Opportunity"),
    LINEAR("linear", "Linear Combination"),
    WEIGHTED("weighted", "Weighted");

    public static final String SYSTEM = "http://terminology.hl7.org/CodeSystem/composite-measure-scoring";

    private final String code;
    private final String display;

    CompositeMeasureScoring(String code, String display) {
        this.code = code;
        this.display = display;
    }

    private static final Map<String, CompositeMeasureScoring> lookup = new HashMap<>();

    static {
        for (CompositeMeasureScoring cms : CompositeMeasureScoring.values()) {
            lookup.put(cms.toCode(), cms);
        }
    }

    public static CompositeMeasureScoring fromCode(String code) {
        if (code != null && !code.isEmpty()) {
            return lookup.get(code);
        }
        return null;
    }

    public String toCode() {
        return this.code;
    }

    public String getSystem() {
        return SYSTEM;
    }

    public String getDisplay() {
        return this.display;
    }
}
