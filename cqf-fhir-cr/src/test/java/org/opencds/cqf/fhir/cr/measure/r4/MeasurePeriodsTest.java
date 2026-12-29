package org.opencds.cqf.fhir.cr.measure.r4;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.CodeType;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.Encounter;
import org.hl7.fhir.r4.model.Expression;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.MeasureReport;
import org.hl7.fhir.r4.model.Parameters;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Period;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.runtime.Interval;
import org.opencds.cqf.fhir.cql.Engines;
import org.opencds.cqf.fhir.cr.measure.MeasureEvaluationOptions;
import org.opencds.cqf.fhir.cr.measure.MeasureRun;
import org.opencds.cqf.fhir.cr.measure.MeasureService;
import org.opencds.cqf.fhir.cr.measure.common.LibraryPeriods;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.helper.DateHelper;
import org.opencds.cqf.fhir.cr.measure.pipeline.ScoredReport;
import org.opencds.cqf.fhir.utility.repository.InMemoryFhirRepository;

/** Measures of one batch can have different measurement periods. Each has to come out as it does alone. */
class MeasurePeriodsTest {

    private static final FhirContext FHIR_CONTEXT = FhirContext.forR4Cached();

    /** Encounters in 2021, 2022, 2022, 2023, 2023 and 2023. */
    private static final int[] YEARS = {2021, 2022, 2022, 2023, 2023, 2023};

    enum Shared {
        /** What the measures share doesn't depend on the period. */
        WITHOUT_PERIOD("""
                context Patient
                define "All": [Encounter]
                define function "In"(period Interval<DateTime>): "All" E where E.period starts during period
                """),
        /** The measures share a library that has a period of its own. */
        WITH_PERIOD("""
                parameter "Measurement Period" Interval<DateTime>
                    default Interval[@2021-01-01T00:00:00.0, @2021-12-31T23:59:59.999]
                context Patient
                define "All": [Encounter]
                define "In period": "All" E where E.period starts during "Measurement Period"
                """);

        private final String cql;

        Shared(String cql) {
            this.cql = cql;
        }

        String measure(String name, String type, String defaultPeriod) {
            var found = this == WITH_PERIOD
                    ? "Shared.\"In period\""
                    : "Shared.\"All\" E where E.period starts during \"Measurement Period\"";
            return header(name) + """
                    include Shared called Shared
                    parameter "Measurement Period" Interval<%s> %s
                    context Patient
                    define "Found": %s
                    define function "Year"(encounter Encounter): Coalesce(year from start of "Measurement Period", 0)
                    """.formatted(type, defaultPeriod, found);
        }
    }

    private static String year(int year) {
        return "default Interval[@%d-01-01T00:00:00.0, @%d-12-31T23:59:59.999]".formatted(year, year);
    }

    @ParameterizedTest
    @EnumSource(Shared.class)
    void eachMeasureUsesItsOwnDefault(Shared shared) {
        var content = Map.of(
                "M2022", shared.measure("M2022", "DateTime", year(2022)),
                "M2023", shared.measure("M2023", "DateTime", year(2023)),
                "Again2022", shared.measure("Again2022", "DateTime", year(2022)));
        var expected = Map.of("M2022", 2, "M2023", 3, "Again2022", 2);

        var names = new ArrayList<>(List.of("M2022", "M2023", "Again2022"));
        for (int order = 0; order < names.size(); order++) {
            Collections.rotate(names, 1);
            for (var type : List.of(MeasureEvalType.POPULATION, MeasureEvalType.SUBJECT)) {
                var reports = new Batch(shared, content, names).reports(null, type);
                for (int i = 0; i < names.size(); i++) {
                    var name = names.get(i);
                    assertEquals(expected.get(name), count(reports.get(i)), name + " in " + names);
                    var year = name.endsWith("2022") ? 2022 : 2023;
                    // The function is called when all measures have been evaluated
                    assertEquals(
                            year,
                            reports.get(i)
                                    .getGroupFirstRep()
                                    .getMeasureScore()
                                    .getValue()
                                    .intValue());
                    assertEquals(
                            year,
                            reports.get(i)
                                    .getPeriod()
                                    .getEnd()
                                    .toInstant()
                                    .atZone(ZoneOffset.UTC)
                                    .getYear());
                }
            }
        }
    }

    /** A change of parameters makes the engine evaluate shared libraries again. */
    @Test
    void onlyASharedLibraryWithAPeriodNeedsMoreThanOneEvaluation() {
        for (var shared : Shared.values()) {
            var content = Map.of(
                    "M2022", shared.measure("M2022", "DateTime", year(2022)),
                    "M2023", shared.measure("M2023", "DateTime", year(2023)),
                    "Again2022", shared.measure("Again2022", "DateTime", year(2022)));
            var batch = new Batch(shared, content, List.of("M2022", "M2023", "Again2022"));

            var groups = batch.periods(null).groups();
            assertEquals(shared == Shared.WITH_PERIOD ? 2 : 1, groups.size());
            assertEquals(1, batch.periods(period2022()).groups().size());
        }
    }

    @ParameterizedTest
    @EnumSource(Shared.class)
    void aRequestedPeriodHasTheTypeOfEachLibrary(Shared shared) {
        var dates = header("Dates") + """
                parameter "Measurement Period" Interval<Date>
                context Patient
                define "Found": [Encounter] E where date from start of E.period in "Measurement Period"
                define function "Year"(encounter Encounter): year from start of "Measurement Period"
                """;
        var content = Map.of("Dates", dates, "DateTimes", shared.measure("DateTimes", "DateTime", year(2023)));

        for (var names : List.of(List.of("Dates", "DateTimes"), List.of("DateTimes", "Dates"))) {
            var reports = new Batch(shared, content, names).reports(period2022(), MeasureEvalType.POPULATION);
            assertEquals(
                    List.of(2, 2),
                    reports.stream().map(MeasurePeriodsTest::count).toList());
            assertEquals(
                    List.of(),
                    reports.stream().flatMap(r -> r.getContained().stream()).toList());
        }
    }

    @ParameterizedTest
    @EnumSource(Shared.class)
    void aMeasureWithoutADefaultDoesNotGetThatOfAnother(Shared shared) {
        var content = Map.of(
                "None", shared.measure("None", "DateTime", ""),
                "M2022", shared.measure("M2022", "DateTime", year(2022)));
        // Alone, without a period, the shared library uses its own: 2021
        var alone = new Batch(shared, content, List.of("None")).reports(null, MeasureEvalType.POPULATION);
        assertEquals(shared == Shared.WITH_PERIOD ? 1 : 0, count(alone.get(0)));

        for (var names : List.of(List.of("None", "M2022"), List.of("M2022", "None"))) {
            var reports = new Batch(shared, content, names).reports(null, MeasureEvalType.SUBJECT);
            assertEquals(count(alone.get(0)), count(reports.get(names.indexOf("None"))), names.toString());
            assertEquals(2, count(reports.get(names.indexOf("M2022"))), names.toString());
            assertNull(reports.get(names.indexOf("None")).getPeriod().getStart());
        }
    }

    /** As when a cohort is divided between processes. */
    @Test
    void reportsOfTotalsAreThoseOfTheWhole() {
        var shared = Shared.WITH_PERIOD;
        var content = Map.of(
                "M2022", shared.measure("M2022", "DateTime", year(2022)),
                "M2023", shared.measure("M2023", "DateTime", year(2023)));
        var batch = new Batch(shared, content, List.of("M2022", "M2023"));
        var plan = batch.service.plan(batch.measures, null, null, MeasureEvalType.POPULATION);
        var run = batch.service.open(batch.measures, plan, batch.engine);

        var totals = run.totals(List.of("Patient/0"));
        var others = run.totals(List.of("Patient/1"));
        for (int i = 0; i < totals.size(); i++) {
            totals.get(i).merge(others.get(i));
        }

        var whole = run.reports(List.of("Patient/0", "Patient/1"));
        assertEquals(canonical(whole), canonical(run.reportsOf(totals)));
        assertEquals(List.of(4, 6), whole.stream().map(r -> count(r.report())).toList());
    }

    /** The period is written in its CQL, so asking for another cannot change it. */
    @Test
    void aMeasureWithoutTheParameterReportsItsEffectivePeriod() {
        var fixed = """
                context Patient
                define private "Measurement period": Interval[@2023-01-01, @2023-12-31]
                define "Found": [Encounter] E where date from start of E.period in "Measurement period"
                define function "Year"(encounter Encounter): year from start of "Measurement period"
                """;
        var named = "parameter \"Measurement period\" Interval<Date> default Interval[@2023-01-01, @2023-12-31]\n"
                + fixed.replace("define private \"Measurement period\": Interval[@2023-01-01, @2023-12-31]\n", "");
        var shared = Shared.WITHOUT_PERIOD;
        var content = Map.of(
                "Fixed", header("Fixed") + fixed,
                "Named", header("Named") + named,
                "Standard", shared.measure("Standard", "DateTime", year(2023)));
        for (var requested : Arrays.asList(null, period2022())) {
            var batch = new Batch(shared, content, List.of("Fixed", "Named", "Standard"));
            batch.measures.forEach(measure -> measure.getEffectivePeriod()
                    .setStartElement(new DateTimeType("2023-01-01T00:00:00.000Z"))
                    .setEndElement(new DateTimeType("2023")));
            var reports = batch.reports(requested, MeasureEvalType.POPULATION);
            for (var report : reports.subList(0, 2)) {
                assertEquals(3, count(report));
                assertEquals("2023-01-01", report.getPeriod().getStartElement().getValueAsString());
                assertEquals("2023-12-31", report.getPeriod().getEndElement().getValueAsString());
                assertFalse(report.hasContained());
            }
            // One with the parameter can be evaluated for any period, whatever its effective period
            var standard = reports.get(2);
            assertEquals(requested == null ? 3 : 2, count(standard));
            assertEquals(
                    requested == null ? 2023 : 2022,
                    standard.getPeriod()
                            .getStart()
                            .toInstant()
                            .atZone(ZoneOffset.UTC)
                            .getYear());
        }
    }

    /** Its type error would otherwise only be found if the CQL uses the period. */
    @Test
    void aRequestedPeriodMustBeAPeriod() {
        var shared = Shared.WITHOUT_PERIOD;
        var content = Map.of("Unused", header("Unused") + """
                parameter "Measurement Period" Interval<DateTime>
                context Patient
                define "Found": [Encounter]
                define function "Year"(encounter Encounter): 1
                """);
        var batch = new Batch(shared, content, List.of("Unused"));
        var parameters = new Parameters().addParameter("Measurement Period", "2022");
        var plan = batch.service.plan(batch.measures, null, parameters, MeasureEvalType.POPULATION);

        var error = assertThrows(
                InvalidRequestException.class, () -> batch.service.open(batch.measures, plan, batch.engine));
        assertEquals("The parameter \"Measurement Period\" must be a period, but is: '2022'", error.getMessage());
    }

    /** What the measure includes can have the parameter, and then a request matters. */
    @Test
    void anIncludedParameterCounts() {
        var content = Map.of("Including", header("Including") + """
                include Shared called Shared
                context Patient
                define "Found": Shared."In period"
                define function "Year"(encounter Encounter): 1
                """);
        var batch = new Batch(Shared.WITH_PERIOD, content, List.of("Including"));
        batch.measures
                .get(0)
                .getEffectivePeriod()
                .setStartElement(new DateTimeType("2023"))
                .setEndElement(new DateTimeType("2023"));

        var report = batch.reports(period2022(), MeasureEvalType.POPULATION).get(0);
        assertEquals(2, count(report));
        assertEquals(
                2022,
                report.getPeriod().getStart().toInstant().atZone(ZoneOffset.UTC).getYear());
    }

    /** The engine keeps the parameters of an earlier request, and what it evaluated with them. */
    @ParameterizedTest
    @EnumSource(Shared.class)
    void anEngineCanBeUsedForAnotherRequest(Shared shared) {
        var content = Map.of(
                "None", shared.measure("None", "DateTime", ""),
                "M2022", shared.measure("M2022", "DateTime", year(2022)),
                "M2023", shared.measure("M2023", "DateTime", year(2023)));
        var names = List.of("None", "M2022", "M2023");
        var reused = new Batch(shared, content, names);
        var requests = new ArrayList<Request>();
        for (var period : Arrays.asList(null, period(2021), period2022())) {
            requests.add(new Request(names, period));
            names.forEach(name -> requests.add(new Request(List.of(name), period)));
        }

        // Every request after every other
        for (var first : requests) {
            for (var second : requests) {
                for (var request : List.of(first, second)) {
                    assertEquals(
                            alone(shared, content, request),
                            canonicalReports(reused.reports(request)),
                            () -> second + " after " + first);
                }
            }
        }
    }

    /** One that was opened first is not changed by another, either. */
    @Test
    void runsCanTakeTurnsOnAnEngine() {
        var shared = Shared.WITH_PERIOD;
        var content = Map.of(
                "M2022", shared.measure("M2022", "DateTime", year(2022)),
                "M2023", shared.measure("M2023", "DateTime", year(2023)));
        var batch = new Batch(shared, content, List.of("M2022", "M2023"));
        var defaults = batch.open(new Request(List.of("M2022", "M2023"), null));
        var requested = batch.open(new Request(List.of("M2022", "M2023"), period(2021)));

        for (int turn = 0; turn < 2; turn++) {
            assertEquals(List.of(2, 3), counts(defaults.reports(List.of("Patient/0"))));
            assertEquals(List.of(1, 1), counts(requested.reports(List.of("Patient/0"))));
        }
    }

    /** What cannot be evaluated is an error of that measure only. */
    @Test
    void aMissingIncludedLibraryDoesNotStopTheOthers() {
        var shared = Shared.WITH_PERIOD;
        var content =
                Map.of("Broken", header("Broken") + """
                        include Missing called Missing
                        parameter "Measurement Period" Interval<DateTime>
                        context Patient
                        define "Found": Missing."Found"
                        define function "Year"(encounter Encounter): 1
                        """, "M2023", shared.measure("M2023", "DateTime", year(2023)));
        for (var requested : Arrays.asList(null, period2022())) {
            var reports = new Batch(shared, content, List.of("Broken", "M2023"))
                    .reports(requested, MeasureEvalType.POPULATION);
            assertEquals(MeasureReport.MeasureReportStatus.ERROR, reports.get(0).getStatus());
            assertEquals(requested == null ? 3 : 2, count(reports.get(1)));
        }
    }

    private record Request(List<String> names, Interval period) {}

    private static final Map<String, List<String>> ALONE = new HashMap<>();

    /** On an engine of its own. */
    private static List<String> alone(Shared shared, Map<String, String> content, Request request) {
        return ALONE.computeIfAbsent(
                shared + " " + request,
                k -> canonicalReports(new Batch(shared, content, List.copyOf(content.keySet())).reports(request)));
    }

    private static List<Integer> counts(List<ScoredReport<MeasureReport>> reports) {
        return reports.stream().map(report -> count(report.report())).toList();
    }

    private static List<String> canonicalReports(List<MeasureReport> reports) {
        return CanonicalReports.canonical(reports);
    }

    private static List<String> canonical(List<ScoredReport<MeasureReport>> reports) {
        return CanonicalReports.canonical(
                reports.stream().map(ScoredReport::report).toList());
    }

    private static Interval period2022() {
        return period(2022);
    }

    private static Interval period(int year) {
        return DateHelper.buildMeasurementPeriodInterval(
                ZonedDateTime.parse(year + "-01-01T00:00:00Z"), ZonedDateTime.parse(year + "-12-31T23:59:59Z"));
    }

    private static int count(MeasureReport report) {
        return report.getGroupFirstRep().getPopulationFirstRep().getCount();
    }

    private static final class Batch {
        private final MeasureService<Measure, MeasureReport> service;
        private final List<Measure> measures;
        private final CqlEngine engine;

        Batch(Shared shared, Map<String, String> content, List<String> names) {
            var bundle = new Bundle().setType(Bundle.BundleType.COLLECTION);
            add(bundle, library("Shared", header("Shared") + shared.cql));
            content.forEach((name, cql) -> add(bundle, library(name, cql)));
            for (int patient = 0; patient < 2; patient++) {
                var id = "Patient/" + patient;
                add(bundle, new Patient().setId(id));
                for (int i = 0; i < YEARS.length; i++) {
                    var start = new DateTimeType(YEARS[i] + "-06-01T10:00:00Z");
                    add(
                            bundle,
                            new Encounter()
                                    .setStatus(Encounter.EncounterStatus.FINISHED)
                                    .setSubject(new Reference(id))
                                    .setPeriod(new Period().setStartElement(start))
                                    .setId("Encounter/" + patient + "-" + i));
                }
            }
            var repository = new InMemoryFhirRepository(FHIR_CONTEXT, bundle);
            service =
                    new MeasureService<>(new R4MeasureVersion(), repository, MeasureEvaluationOptions.defaultOptions());
            engine = Engines.forRepository(repository);
            measures = names.stream().map(MeasurePeriodsTest::measure).toList();
        }

        List<MeasureReport> reports(Interval period, MeasureEvalType type) {
            var plan = service.plan(measures, period, null, type);
            return service.open(measures, plan, engine).reports(List.of("Patient/0")).stream()
                    .map(ScoredReport::report)
                    .toList();
        }

        List<MeasureReport> reports(Request request) {
            return open(request).reports(List.of("Patient/0")).stream()
                    .map(ScoredReport::report)
                    .toList();
        }

        MeasureRun<Measure, MeasureReport> open(Request request) {
            var requested =
                    request.names().stream().map(MeasurePeriodsTest::measure).toList();
            var plan = service.plan(requested, request.period(), null, MeasureEvalType.POPULATION);
            return service.open(requested, plan, engine);
        }

        LibraryPeriods periods(Interval period) {
            return new LibraryPeriods(
                    period,
                    engine,
                    measures.stream()
                            .map(measure -> new org.hl7.elm.r1.VersionedIdentifier().withId(measure.getName()))
                            .toList(),
                    List.of(),
                    Map.of());
        }
    }

    private static Measure measure(String name) {
        var measure = new Measure();
        measure.setId(name);
        measure.setName(name).setUrl("http://example.com/Measure/" + name);
        measure.addLibrary("http://example.com/Library/" + name);
        measure.setScoring(concept("http://terminology.hl7.org/CodeSystem/measure-scoring", "continuous-variable"));
        measure.addExtension(
                "http://hl7.org/fhir/us/cqfmeasures/StructureDefinition/cqfm-populationBasis",
                new CodeType("Encounter"));
        var group = measure.addGroup();
        for (var type : List.of("initial-population", "measure-population")) {
            group.addPopulation()
                    .setCode(concept("http://terminology.hl7.org/CodeSystem/measure-population", type))
                    .setCriteria(
                            new Expression().setLanguage("text/cql-identifier").setExpression("Found"))
                    .setId(type);
        }
        var observation = group.addPopulation();
        observation
                .setCode(concept("http://terminology.hl7.org/CodeSystem/measure-population", "measure-observation"))
                .setCriteria(new Expression().setLanguage("text/cql-identifier").setExpression("Year"));
        observation.setId("measure-observation");
        observation.addExtension(
                "http://hl7.org/fhir/us/cqfmeasures/StructureDefinition/cqfm-criteriaReference",
                new org.hl7.fhir.r4.model.StringType("measure-population"));
        observation.addExtension(
                "http://hl7.org/fhir/us/cqfmeasures/StructureDefinition/cqfm-aggregateMethod",
                new org.hl7.fhir.r4.model.StringType("median"));
        return measure;
    }

    private static CodeableConcept concept(String system, String code) {
        return new CodeableConcept().addCoding(new Coding(system, code, null));
    }

    private static String header(String name) {
        return """
                library %s
                using FHIR version '4.0.1'
                include FHIRHelpers version '4.0.1'
                """.formatted(name);
    }

    private static Library library(String name, String cql) {
        var library = new Library();
        library.setId("Library/" + name);
        library.setName(name).setUrl("http://example.com/Library/" + name);
        library.addContent().setContentType("text/cql").setData(cql.getBytes(StandardCharsets.UTF_8));
        return library;
    }

    private static void add(Bundle bundle, org.hl7.fhir.instance.model.api.IAnyResource resource) {
        bundle.addEntry().setResource((Resource) resource);
    }
}
