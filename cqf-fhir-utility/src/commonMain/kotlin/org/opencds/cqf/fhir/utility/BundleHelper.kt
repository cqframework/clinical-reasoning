package org.opencds.cqf.fhir.utility

import org.opencds.cqf.fhir.context.FhirContext
import org.opencds.cqf.fhir.context.FhirVersionEnum
import org.opencds.cqf.fhir.context.RuntimeSearchParam
import org.opencds.cqf.fhir.instance.model.api.IBaseBackboneElement
import org.opencds.cqf.fhir.instance.model.api.IBaseBundle
import org.opencds.cqf.fhir.instance.model.api.IBaseResource
import org.opencds.cqf.fhir.instance.model.api.IIdType

expect object BundleHelper {
    fun getEntryFirstRep(bundle: IBaseBundle): IBaseBackboneElement?

    fun getEntryResourceFirstRep(bundle: IBaseBundle): IBaseResource?

    fun getEntryResources(bundle: IBaseBundle): MutableList<IBaseResource>

    fun getEntryResource(fhirVersion: FhirVersionEnum, entry: IBaseBackboneElement): IBaseResource?

    fun isEntryRequestPut(fhirVersion: FhirVersionEnum, entry: IBaseBackboneElement): Boolean

    fun isEntryRequestPost(fhirVersion: FhirVersionEnum, entry: IBaseBackboneElement): Boolean

    fun isEntryRequestDelete(fhirVersion: FhirVersionEnum, entry: IBaseBackboneElement): Boolean

    fun isEntryRequestGet(fhirVersion: FhirVersionEnum, entry: IBaseBackboneElement): Boolean

    fun <T : IBaseBackboneElement> getEntry(bundle: IBaseBundle): MutableList<T?>

    fun getEntryRequestId(fhirVersion: FhirVersionEnum, entry: IBaseBackboneElement): IIdType?

    fun getBundleEntryResourceIds(
        fhirContext: FhirContext,
        bundle: IBaseBundle,
    ): MutableList<IIdType?>

    fun getBundleEntryResourceIds(
        fhirVersion: FhirVersionEnum,
        bundle: IBaseBundle,
    ): MutableList<IIdType?>

    fun getEntryRequestUrl(fhirVersion: FhirVersionEnum, entry: IBaseBackboneElement): String?

    fun setEntry(bundle: IBaseBundle, entries: MutableList<out IBaseBackboneElement>)

    fun addEntry(bundle: IBaseBundle, entry: IBaseBackboneElement?): IBaseBundle

    fun newBundle(fhirVersion: FhirVersionEnum, type: String?): IBaseBundle

    fun newBundle(fhirVersion: FhirVersionEnum, id: String?, type: String?): IBaseBundle

    fun newBundle(fhirVersion: FhirVersionEnum): IBaseBundle

    fun setBundleType(bundle: IBaseBundle, bundleType: String?): IBaseBundle?

    fun setBundleTotal(bundle: IBaseBundle, total: Int): IBaseBundle?

    fun newEntry(fhirVersion: FhirVersionEnum): IBaseBackboneElement

    fun newEntryWithResource(resource: IBaseResource): IBaseBackboneElement

    fun newEntryWithResponse(
        fhirVersion: FhirVersionEnum,
        response: IBaseBackboneElement?,
    ): IBaseBackboneElement?

    fun newResponseWithLocation(
        fhirVersion: FhirVersionEnum,
        location: String?,
    ): IBaseBackboneElement?

    fun newRequest(
        fhirVersion: FhirVersionEnum,
        method: String?,
        url: String?,
    ): IBaseBackboneElement

    fun newRequest(fhirVersion: FhirVersionEnum, method: String?): IBaseBackboneElement?

    fun setRequestUrl(
        fhirVersion: FhirVersionEnum,
        request: IBaseBackboneElement,
        url: String?,
    ): IBaseBackboneElement?

    fun setRequestIfNoneExist(
        fhirVersion: FhirVersionEnum,
        request: IBaseBackboneElement,
        ifNoneExist: String?,
    ): IBaseBackboneElement?

    fun setEntryFullUrl(
        fhirVersion: FhirVersionEnum,
        entry: IBaseBackboneElement,
        fullUrl: String?,
    ): IBaseBackboneElement?

    fun setEntryRequest(
        fhirVersion: FhirVersionEnum,
        entry: IBaseBackboneElement,
        request: IBaseBackboneElement?,
    ): IBaseBackboneElement?

    fun resourceToRuntimeSearchParam(resource: IBaseResource): RuntimeSearchParam
}
