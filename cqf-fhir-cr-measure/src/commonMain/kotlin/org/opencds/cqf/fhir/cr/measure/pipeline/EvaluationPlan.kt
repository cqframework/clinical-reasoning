package org.opencds.cqf.fhir.cr.measure.pipeline

import kotlin.jvm.JvmName
import org.opencds.cqf.fhir.cr.measure.common.CqlPlan
import org.opencds.cqf.fhir.cr.measure.common.JvmSerializable
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode
import org.opencds.cqf.fhir.cr.measure.common.immutableCopy

/**
 * What to evaluate for every member. It is made once for a run, and has all that another process
 * needs to know to take part in it, besides where to find libraries, terminology and data.
 *
 * @param evalType decides what a member's rows carry besides membership: an individual report shows
 *   evidence, and a subject list needs the members of each population
 * @param cql null if the CQL has been evaluated already
 */
class EvaluationPlan(
    measures: List<MeasureDef>,
    @get:JvmName("evalType") val evalType: MeasureEvalType,
    @get:JvmName("evidenceMode") val evidenceMode: SupportingEvidenceMode,
    @get:JvmName("cql") val cql: CqlPlan?,
) : JvmSerializable {

    @get:JvmName("measures") val measures: List<MeasureDef> = measures.immutableCopy()

    /** For CQL results from earlier. */
    constructor(
        measures: List<MeasureDef>,
        evalType: MeasureEvalType,
        evidenceMode: SupportingEvidenceMode,
    ) : this(measures, evalType, evidenceMode, null)

    constructor(
        cql: CqlPlan,
        evalType: MeasureEvalType,
        evidenceMode: SupportingEvidenceMode,
    ) : this(cql.definitions(), evalType, evidenceMode, cql)

    internal fun isIndividual(): Boolean =
        evalType == MeasureEvalType.SUBJECT || evalType == MeasureEvalType.PATIENT

    internal fun listsMembers(): Boolean =
        evalType == MeasureEvalType.SUBJECTLIST || evalType == MeasureEvalType.PATIENTLIST
}
