package org.opencds.cqf.fhir.cr.measure.common

import kotlin.jvm.JvmName
import kotlin.jvm.JvmOverloads
import kotlin.jvm.JvmStatic

/**
 * What a measure defines, in terms that are the same for every FHIR version. It is immutable and
 * has no results: evaluation reads it, and what evaluation produces is kept in rows and totals. It
 * is serializable so that it can be sent to the processes that evaluate subjects.
 *
 * @param qualifiedId such as `Measure/measure123`, without a server or version
 */
class MeasureDef
@JvmOverloads
constructor(
    private val qualifiedId: String?,
    @get:JvmName("url") val url: String?,
    @get:JvmName("version") val version: String?,
    groups: List<GroupDef>,
    sdes: List<SdeDef>,
    @get:JvmName("effectivePeriod") val effectivePeriod: EffectivePeriod? = null,
) : JvmSerializable {

    @get:JvmName("groups") val groups: List<GroupDef> = groups.immutableCopy()

    @get:JvmName("sdes") val sdes: List<SdeDef> = sdes.immutableCopy()

    /** For "Measure/measure123" this is "measure123". */
    @get:JvmName("id")
    val id: String?
        get() = qualifiedId?.substringAfterLast('/')

    /** For "Measure/measure123" this is "Measure/measure123". */
    @get:JvmName("idWithFhirResourceQualifier")
    val idWithFhirResourceQualifier: String?
        get() = qualifiedId

    // We need to limit the contract of equality to id, url, and version only
    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is MeasureDef &&
                qualifiedId == other.qualifiedId &&
                url == other.url &&
                version == other.version)

    // We need to limit the contract of equality to id, url, and version only
    override fun hashCode(): Int =
        31 * (31 * qualifiedId.hashCode() + url.hashCode()) + version.hashCode()

    override fun toString(): String =
        "MeasureDef[id='$qualifiedId', url='$url', version='$version', groups=${groups.size}, sdes=${sdes.size}]"

    companion object {
        @JvmStatic
        fun fromIdAndUrl(qualifiedId: String?, url: String?): MeasureDef =
            MeasureDef(qualifiedId, url, null, emptyList(), emptyList())
    }
}
