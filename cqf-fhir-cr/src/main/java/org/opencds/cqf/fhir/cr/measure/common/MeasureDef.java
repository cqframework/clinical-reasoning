package org.opencds.cqf.fhir.cr.measure.common;

import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;
import org.hl7.fhir.instance.model.api.IIdType;

/**
 * What a measure defines, in terms that are the same for every FHIR version. It is immutable and has
 * no results: evaluation reads it, and what evaluation produces is kept in rows and totals. It is
 * serializable so that it can be sent to the processes that evaluate subjects.
 */
public final class MeasureDef implements Serializable {

    private final IIdType idType;

    @Nullable
    private final String url;

    private final String version;
    private final List<GroupDef> groups;
    private final List<SdeDef> sdes;

    @Nullable
    private final EffectivePeriod effectivePeriod;

    public static MeasureDef fromIdAndUrl(IIdType idType, @Nullable String url) {
        return new MeasureDef(idType, url, null, null, List.of(), List.of());
    }

    public MeasureDef(
            IIdType idType,
            @Nullable String url,
            String version,
            @Nullable EffectivePeriod effectivePeriod,
            List<GroupDef> groups,
            List<SdeDef> sdes) {
        this.idType = idType;
        this.url = url;
        this.version = version;
        this.effectivePeriod = effectivePeriod;
        this.groups = List.copyOf(groups);
        this.sdes = List.copyOf(sdes);
    }

    public IIdType idType() {
        return this.idType;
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

    @Nullable
    public EffectivePeriod effectivePeriod() {
        return this.effectivePeriod;
    }

    public List<SdeDef> sdes() {
        return this.sdes;
    }

    public List<GroupDef> groups() {
        return this.groups;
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
                .toString();
    }
}
