package org.opencds.cqf.fhir.benchmark.measure.synthetic;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Random;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Condition;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.Encounter;
import org.hl7.fhir.r4.model.Encounter.EncounterStatus;
import org.hl7.fhir.r4.model.Enumerations.AdministrativeGender;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Observation.ObservationStatus;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Period;
import org.hl7.fhir.r4.model.Quantity;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;

/**
 * Generates one synthetic chart Bundle per member. Each chart is seeded by the member's index, so a
 * member's data is identical in every run and does not depend on the size of the cohort.
 * <p>
 * About half of the encounters are cancelled, which the continuous-variable measure excludes. One
 * member in ten is in hospice, which the proportion measures exclude.
 */
public final class SyntheticCohort {

    private static final LocalDate PERIOD_START = LocalDate.of(2024, 1, 1);

    private SyntheticCohort() {}

    public static List<Bundle> generate(int members, int encountersPerMember) {
        var charts = new ArrayList<Bundle>(members);
        for (int i = 0; i < members; i++) {
            charts.add(chart(i, encountersPerMember));
        }
        return charts;
    }

    public static String memberId(int index) {
        return "member-" + index;
    }

    public static Bundle chart(int index, int encounters) {
        var random = new Random(index);
        var id = memberId(index);
        var bundle = new Bundle().setType(Bundle.BundleType.COLLECTION);

        var patient = new Patient();
        patient.setGender(random.nextBoolean() ? AdministrativeGender.FEMALE : AdministrativeGender.MALE);
        patient.setBirthDate(
                toDate(PERIOD_START.minusYears(10L + random.nextInt(70)).atStartOfDay()));
        add(bundle, patient, id);

        if (random.nextInt(10) < 6) {
            add(bundle, condition(id, SyntheticMeasures.DIABETES_CODE), id + "-dm");
        }
        if (random.nextInt(10) == 0) {
            add(bundle, condition(id, SyntheticMeasures.HOSPICE_CODE), id + "-hospice");
        }

        for (int e = 0; e < encounters; e++) {
            var start = PERIOD_START.plusDays(random.nextInt(360)).atTime(8 + random.nextInt(8), 0);
            var encounter = new Encounter();
            encounter.setStatus(e % 2 == 0 ? EncounterStatus.FINISHED : EncounterStatus.CANCELLED);
            encounter.setClass_(new Coding(SyntheticMeasures.CODE_SYSTEM, "AMB", null));
            encounter.setSubject(new Reference("Patient/" + id));
            encounter.setPeriod(new Period().setStart(toDate(start)).setEnd(toDate(start.plusHours(1))));
            add(bundle, encounter, id + "-enc-" + e);

            add(bundle, observation(id, SyntheticMeasures.VITAL_CODE, start.plusMinutes(10), random), id + "-bp-" + e);
            add(bundle, observation(id, SyntheticMeasures.LAB_CODE, start.plusMinutes(30), random), id + "-lab-" + e);
        }
        return bundle;
    }

    private static Condition condition(String memberId, String code) {
        var condition = new Condition();
        condition.setCode(concept(code));
        condition.setSubject(new Reference("Patient/" + memberId));
        return condition;
    }

    private static Observation observation(String memberId, String code, LocalDateTime at, Random random) {
        var observation = new Observation();
        observation.setStatus(ObservationStatus.FINAL);
        observation.setCode(concept(code));
        observation.setSubject(new Reference("Patient/" + memberId));
        observation.setEffective(new DateTimeType(toDate(at)));
        observation.setValue(new Quantity(5 + random.nextInt(8)));
        return observation;
    }

    private static CodeableConcept concept(String code) {
        return new CodeableConcept(new Coding(SyntheticMeasures.CODE_SYSTEM, code, null));
    }

    private static Date toDate(LocalDateTime dateTime) {
        return Date.from(dateTime.toInstant(ZoneOffset.UTC));
    }

    private static void add(Bundle bundle, Resource resource, String id) {
        resource.setId(resource.fhirType() + "/" + id);
        bundle.addEntry().setResource(resource);
    }
}
