package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;
import org.hl7.fhir.instance.model.api.IIdType;

public class MeasureDef {

    private final IIdType idType;

    @Nullable
    private final String url;

    private final String version;
    private final List<GroupDef> groups;
    private final List<SdeDef> sdes;
    private final List<String> errors;

    private final List<SupportingEvidenceDef> evaluatedExpressions;

    // Composite measure data (empty/null for non-composite measures). Populated by the measure def
    // builder when the measure scoring is COMPOSITE. See ComponentDef and CompositeMeasureScoring.
    @Nullable
    private CompositeMeasureScoring compositeScoring;

    private List<ComponentDef> components;

    public static MeasureDef fromIdAndUrl(IIdType idType, @Nullable String url) {
        return new MeasureDef(idType, url, null, List.of(), List.of());
    }

    public MeasureDef(IIdType idType, @Nullable String url, String version, List<GroupDef> groups, List<SdeDef> sdes) {
        this.idType = idType;
        this.url = url;
        this.version = version;
        this.groups = groups;
        this.sdes = sdes;

        this.errors = new ArrayList<>();
        this.evaluatedExpressions = new ArrayList<>();
        this.compositeScoring = null;
        this.components = List.of();
    }

    // This is the raw unqualified ID (ex: for "Measure/measure123", we return "measure123"
    public String id() {
        return this.idType.toUnqualifiedVersionless().getIdPart();
    }

    // This is the qualified FHIR ID (ex: for "Measure/measure123" or "measure123",
    // we return "Measure/measure123"
    public String idWithFhirResourceQualifier() {
        return this.idType.toUnqualifiedVersionless().getValueAsString();
    }

    @Nullable
    public String url() {
        return this.url;
    }

    public String version() {
        return this.version;
    }

    public List<SdeDef> sdes() {
        return this.sdes;
    }

    public List<GroupDef> groups() {
        return this.groups;
    }

    public List<String> errors() {
        return this.errors;
    }

    public void addError(String error) {
        this.errors.add(error);
    }

    public List<SupportingEvidenceDef> evaluatedExpressions() {
        return this.evaluatedExpressions;
    }

    public void addEvaluatedExpression(SupportingEvidenceDef evaluatedExpression) {
        this.evaluatedExpressions.add(evaluatedExpression);
    }

    /** True when this measure is a composite (its measure scoring is {@code COMPOSITE}). */
    public boolean isComposite() {
        return this.compositeScoring != null;
    }

    /** The composite scoring method, or null when this measure is not a composite. */
    @Nullable
    public CompositeMeasureScoring compositeScoring() {
        return this.compositeScoring;
    }

    /** The composite's component measures, or an empty list when this measure is not a composite. */
    public List<ComponentDef> components() {
        return this.components;
    }

    public void setComposite(CompositeMeasureScoring compositeScoring, List<ComponentDef> components) {
        this.compositeScoring = compositeScoring;
        this.components = components == null ? List.of() : List.copyOf(components);
    }

    // We need to limit the contract of equality to id, url, and version only
    @Override
    public boolean equals(Object other) {
        if (other == null || getClass() != other.getClass()) {
            return false;
        }
        MeasureDef that = (MeasureDef) other;
        return Objects.equals(idType, that.idType)
                && Objects.equals(url, that.url)
                && Objects.equals(version, that.version);
    }

    // We need to limit the contract of equality to id, url, and version only
    @Override
    public int hashCode() {
        return Objects.hash(idType, url, version);
    }

    @Override
    public String toString() {
        return new StringJoiner(", ", MeasureDef.class.getSimpleName() + "[", "]")
                .add("idType='" + idType.getValueAsString() + "'")
                .add("url='" + url + "'")
                .add("version='" + version + "'")
                .add("groups=" + groups.size())
                .add("sdes=" + sdes.size())
                .add("evaluatedExpressions=" + evaluatedExpressions.size())
                .add("errors=" + errors)
                .toString();
    }
}
