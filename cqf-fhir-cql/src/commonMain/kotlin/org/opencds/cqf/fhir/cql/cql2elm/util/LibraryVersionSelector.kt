package org.opencds.cqf.fhir.cql.cql2elm.util

import kotlin.math.max
import org.hl7.elm.r1.VersionedIdentifier
import org.opencds.cqf.fhir.context.FhirContext
import org.opencds.cqf.fhir.fhirpath.evaluateFirst
import org.opencds.cqf.fhir.instance.model.api.IBaseResource
import org.opencds.cqf.fhir.instance.model.api.IPrimitiveType
import org.opencds.cqf.fhir.utility.FhirPathCache

class LibraryVersionSelector(fhirContext: FhirContext) {
    private val fhirPath = FhirPathCache.cachedForContext(fhirContext)

    fun select(
        libraryIdentifier: VersionedIdentifier,
        libraries: Collection<IBaseResource?>,
    ): IBaseResource? {
        val targetVersion = libraryIdentifier.version

        var library: IBaseResource? = null
        var maxLibrary: IBaseResource? = null
        var maxVersion: String? = null

        for (l in libraries) {
            if (evaluateString(l!!, "name") != libraryIdentifier.id) {
                continue
            }

            val currentVersion = evaluateString(l, "version")
            if (
                (targetVersion != null &&
                    currentVersion != null &&
                    currentVersion == targetVersion) ||
                    (targetVersion == null && currentVersion == null)
            ) {
                library = l
            }

            if (maxLibrary == null || compareVersions(maxVersion, currentVersion) < 0) {
                maxLibrary = l
                maxVersion = currentVersion
            }
        }

        if (targetVersion == null && maxLibrary != null) {
            library = maxLibrary
        }

        return library
    }

    private fun evaluateString(library: IBaseResource, path: String): String? =
        (fhirPath.evaluateFirst(library, path) as? IPrimitiveType<*>)?.getValueAsString()

    companion object {
        fun compareVersions(version1: String?, version2: String?): Int {
            // Treat null as MAX VERSION
            if (version1 == null && version2 == null) {
                return 0
            }

            if (version1 != null && version2 == null) {
                return -1
            }

            if (version1 == null) {
                return 1
            }

            val string1Values = version1.split(".")
            val string2Values = version2!!.split(".")

            val length = max(string1Values.size, string2Values.size)

            for (i in 0..<length) {
                val v1 = if (i < string1Values.size) string1Values[i].toInt() else 0
                val v2 = if (i < string2Values.size) string2Values[i].toInt() else 0

                // Making sure Version1 bigger than version2
                if (v1 > v2) {
                    return 1
                } else if (v1 < v2) {
                    return -1
                }
            }

            // Both are equal
            return 0
        }
    }
}
