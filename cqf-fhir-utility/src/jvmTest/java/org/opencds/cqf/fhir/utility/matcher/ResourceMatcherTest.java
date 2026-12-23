package org.opencds.cqf.fhir.utility.matcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.RuntimeSearchParam;
import ca.uhn.fhir.model.api.IQueryParameterType;
import ca.uhn.fhir.rest.param.CompositeParam;
import ca.uhn.fhir.rest.param.DateParam;
import ca.uhn.fhir.rest.param.ParamPrefixEnum;
import ca.uhn.fhir.rest.param.ReferenceParam;
import ca.uhn.fhir.rest.param.StringParam;
import ca.uhn.fhir.rest.param.TokenParam;
import ca.uhn.fhir.rest.param.UriParam;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import org.apache.commons.lang3.NotImplementedException;
import org.hl7.fhir.instance.model.api.IBase;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.r4.model.Address;
import org.hl7.fhir.r4.model.DateTimeType;
import org.hl7.fhir.r4.model.DateType;
import org.hl7.fhir.r4.model.Encounter;
import org.hl7.fhir.r4.model.Endpoint;
import org.hl7.fhir.r4.model.Enumerations.PublicationStatus;
import org.hl7.fhir.r4.model.Measure;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Observation.ObservationStatus;
import org.hl7.fhir.r4.model.Organization;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Period;
import org.hl7.fhir.r4.model.Quantity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Note that most of the tests herein could be in one method with
 * a giant parameters method.
 * But it's been broken up (largely) by parameter type for simpler
 * debugging and fixing
 */
class ResourceMatcherTest {

    private static final SimpleDateFormat formatter = new SimpleDateFormat("yyyy-MM-dd");
    private static final SimpleDateFormat dateTimeFormatter = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    // TODO - we should combine the various resource matchers into 1
    // and/or use a factory to produce them (we never mix fhir versions anyways)
    private ResourceMatcherR4 resourceMatcher;

    @BeforeEach
    void before() {
        resourceMatcher = new ResourceMatcherR4();
    }

    // NB: the list of parameters are always OR'd
    // internal compositeparams are always AND'd
    static List<Arguments> coverageParameters() {
        var args = new ArrayList<Arguments>();

        // 1 encounter with date range entirely within search bounds
        {
            var encounter = new Encounter();
            encounter
                    .addLocation()
                    .setPeriod(new Period()
                            .setStart(createDate("2000-01-01 00:00:00"))
                            .setEnd(createDate("2000-12-31 23:59:59")));

            var start = createDate("2000-02-01");
            var end = createDate("2000-11-11");
            var params = new ArrayList<IQueryParameterType>();
            // start <= v <= end || start <= v <= end
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end),
                    new DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start)));

            args.add(Arguments.of("location-period", params, encounter, true));
        }
        // 2 encounter with date range overlapping and after
        {
            var encounter = new Encounter();
            encounter
                    .addLocation()
                    .setPeriod(new Period()
                            .setStart(createDate("2000-01-01 00:00:00"))
                            .setEnd(createDate("2000-12-31 23:59:59")));

            var start = createDate("2000-11-11");
            var end = createDate("2001-11-11");
            var params = new ArrayList<IQueryParameterType>();
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end),
                    new DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start)));

            args.add(Arguments.of("location-period", params, encounter, true));
        }
        // 3 encounter with date range overlapping and before
        {
            var encounter = new Encounter();
            encounter
                    .addLocation()
                    .setPeriod(new Period()
                            .setStart(createDate("2000-01-01 00:00:00"))
                            .setEnd(createDate("2000-12-31 23:59:59")));

            var start = createDate("1999-11-11");
            var end = createDate("2000-11-11");
            var params = new ArrayList<IQueryParameterType>();
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end),
                    new DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start)));

            args.add(Arguments.of("location-period", params, encounter, true));
        }
        // 4 encounter with date range entirely overlapping (and extending on both sides)
        {
            var encounter = new Encounter();
            encounter
                    .addLocation()
                    .setPeriod(new Period()
                            .setStart(createDate("2000-01-01 00:00:00"))
                            .setEnd(createDate("2000-12-31 23:59:59")));

            var start = createDate("1999-11-11");
            var end = createDate("2001-01-01");
            var params = new ArrayList<IQueryParameterType>();
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end),
                    new DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start)));

            args.add(Arguments.of("location-period", params, encounter, true));
        }
        // 5 encounter with date range entirely before
        {
            var encounter = new Encounter();
            encounter
                    .addLocation()
                    .setPeriod(new Period()
                            .setStart(createDate("2000-01-01 00:00:00"))
                            .setEnd(createDate("2000-12-31 23:59:59")));

            var start = createDate("1999-01-01");
            var end = createDate("1999-11-11");
            var params = new ArrayList<IQueryParameterType>();
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end),
                    new DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start)));

            args.add(Arguments.of("location-period", params, encounter, false));
        }
        // 6 encounter with date range entirely after
        {
            var encounter = new Encounter();
            encounter
                    .addLocation()
                    .setPeriod(new Period()
                            .setStart(createDate("2000-01-01 00:00:00"))
                            .setEnd(createDate("2000-12-31 23:59:59")));

            var start = createDate("2001-01-01");
            var end = createDate("2001-11-11");
            var params = new ArrayList<IQueryParameterType>();
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start),
                    new DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end)));

            args.add(Arguments.of("location-period", params, encounter, false));
        }
        // 7 encounter with date range exactly matching
        {
            var start = createDate("2000-01-01 00:00:00");
            var end = createDate("2000-12-31 23:59:59");
            var encounter = new Encounter();
            encounter.addLocation().setPeriod(new Period().setStart(start).setEnd(end));

            var params = new ArrayList<IQueryParameterType>();
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start),
                    new DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end)));

            args.add(Arguments.of("location-period", params, encounter, true));
        }
        // 8 encounter with date range starting at endpoint (not in range)
        {
            var start = createDate(dateTimeFormatter, "2000-01-01 00:00:00");
            var end = createDate(dateTimeFormatter, "2000-12-31 23:59:59");
            var encounter = new Encounter();
            encounter
                    .addLocation()
                    .setPeriod(new Period().setStart(end).setEnd(createDate(dateTimeFormatter, "2001-02-02 00:00:00")));

            var params = new ArrayList<IQueryParameterType>();
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start),
                    new DateParam(ParamPrefixEnum.LESSTHAN, end)));

            args.add(Arguments.of("location-period", params, encounter, false));
        }
        // 9 encounter with date range ending at startpoint (not in range)
        {
            var start = createDate("2000-01-01 00:00:00");
            var end = createDate("2000-12-31 23:59:59");
            var encounter = new Encounter();
            encounter
                    .addLocation()
                    .setPeriod(new Period().setStart(createDate("1999-02-02")).setEnd(start));

            var params = new ArrayList<IQueryParameterType>();
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.GREATERTHAN, start),
                    new DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end)));

            args.add(Arguments.of("location-period", params, encounter, false));
        }
        // 10 same as case 1 (encounter with date range entirely within search bounds)
        //      but with the composite params flipped for robust-ness
        {
            var encounter = new Encounter();
            encounter
                    .addLocation()
                    .setPeriod(new Period()
                            .setStart(createDate("2000-01-01 00:00:00"))
                            .setEnd(createDate("2000-12-31 23:59:59")));

            var start = createDate("2000-02-01");
            var end = createDate("2000-11-11");
            var params = new ArrayList<IQueryParameterType>();
            // start <= v <= end || start <= v <= end
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start),
                    new DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end)));

            args.add(Arguments.of("location-period", params, encounter, true));
        }
        // 11 Observation with valueDateTime after range
        {
            var obs = new Observation();
            obs.setValue(new DateTimeType().setValue(createDate(dateTimeFormatter, "2001-03-14 02:59:00")));
            obs.setStatus(ObservationStatus.CORRECTED);

            var start = createDate("2000-02-01");
            var end = createDate("2000-11-11");
            var params = new ArrayList<IQueryParameterType>();
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start),
                    new DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end)));

            args.add(Arguments.of("value-date", params, obs, false));
        }
        // 12 Observation with valueDateTime before range
        {
            var obs = new Observation();
            obs.setValue(new DateTimeType().setValue(createDate(dateTimeFormatter, "1999-03-14 02:59:00")));
            obs.setStatus(ObservationStatus.CORRECTED);

            var start = createDate("2000-02-01");
            var end = createDate("2000-11-11");
            var params = new ArrayList<IQueryParameterType>();
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start),
                    new DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end)));

            args.add(Arguments.of("value-date", params, obs, false));
        }
        // 13 Observation with valueDateTime within range
        {
            var obs = new Observation();
            obs.setValue(new DateTimeType().setValue(createDate(dateTimeFormatter, "2000-03-14 02:59:00")));
            obs.setStatus(ObservationStatus.CORRECTED);

            var start = createDate("2000-02-01");
            var end = createDate("2000-11-11");
            var params = new ArrayList<IQueryParameterType>();
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start),
                    new DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end)));

            args.add(Arguments.of("value-date", params, obs, true));
        }
        // 14 Observation with valueDateTime exactly on startpoint of range
        {
            var start = createDate("2000-02-01");
            var end = createDate("2000-11-11");
            var obs = new Observation();
            obs.setValue(new DateTimeType().setValue(start));
            obs.setStatus(ObservationStatus.CORRECTED);

            var params = new ArrayList<IQueryParameterType>();
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start),
                    new DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end)));

            args.add(Arguments.of("value-date", params, obs, true));
        }
        // 15 Observation with valueDateTime exactly on starting point of range (with more specificity)
        {
            var start = createDate("2000-01-01 00:00:00");
            var end = createDate("2000-12-31 23:59:59");
            var obs = new Observation();
            obs.setValue(new DateTimeType().setValue(end));
            obs.setStatus(ObservationStatus.CORRECTED);

            var params = new ArrayList<IQueryParameterType>();
            params.add(new CompositeParam<>(
                    new DateParam(ParamPrefixEnum.GREATERTHAN_OR_EQUALS, start),
                    new DateParam(ParamPrefixEnum.LESSTHAN_OR_EQUALS, end)));

            args.add(Arguments.of("value-date", params, obs, true));
        }
        // 16 Observation with valueDateTime that doesn't equal an exact match
        {
            var date = createDate(dateTimeFormatter, "2000-03-14 01:59:00");
            var obs = new Observation();
            obs.setValue(new DateTimeType().setValue(date));
            obs.setStatus(ObservationStatus.CORRECTED);

            var params = new ArrayList<IQueryParameterType>();
            params.add(new DateParam(ParamPrefixEnum.NOT_EQUAL, date));

            args.add(Arguments.of("value-date", params, obs, false));
        }
        // 17 Observation with valueDateTime that doesn't match
        {
            var date = createDate(dateTimeFormatter, "2000-03-14 01:59:00");
            var obs = new Observation();
            obs.setValue(new DateTimeType().setValue(date));
            obs.setStatus(ObservationStatus.CORRECTED);

            var params = new ArrayList<IQueryParameterType>();
            params.add(new DateParam(ParamPrefixEnum.NOT_EQUAL, createDate(dateTimeFormatter, "2000-01-01 00:00:01")));

            args.add(Arguments.of("value-date", params, obs, true));
        }

        return args;
    }

    @ParameterizedTest
    @MethodSource({"coverageParameters", "stringLikeMatchParameters", "tokenMatchingParameters"})
    void matches_worksAsExpected(
            String spName, List<IQueryParameterType> params, IBaseResource resource, boolean expectedMatch) {
        var matches = resourceMatcher.matches(spName, params, resource);
        assertEquals(expectedMatch, matches);
    }

    static List<Arguments> stringLikeMatchParameters() {
        var args = new ArrayList<Arguments>();

        // 1 Measure with exactly matching uri
        {
            var measure = new Measure();
            measure.setUrl("http://example.com");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new UriParam().setValue("http://example.com"));

            args.add(Arguments.of("url", params, measure, true));
        }
        // 2 Measure with a non-matching uri
        {
            var measure = new Measure();
            measure.setUrl("http://example.net");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new UriParam().setValue("http://example.com"));

            args.add(Arguments.of("url", params, measure, false));
        }
        // 3 Measure with matching name
        {
            var measure = new Measure();
            measure.setName("measure-1");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new StringParam("measure-1"));

            args.add(Arguments.of("name", params, measure, true));
        }
        // 4 Measure with matching name
        {
            var measure = new Measure();
            measure.setName("measure-1");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new StringParam("measure-2"));

            args.add(Arguments.of("name", params, measure, false));
        }
        // 5 Organization with single matching endpoint reference only
        {
            var organization = new Organization();
            organization.addEndpoint().setReference("Endpoint/123");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new ReferenceParam("Endpoint/123"));

            args.add(Arguments.of("endpoint", params, organization, true));
        }
        // 6 Organization with an attached matching endpoint
        {
            var ep = new Endpoint();
            ep.setId("Endpoint/123");
            var organization = new Organization();
            organization.addEndpoint().setResource(ep);

            var params = new ArrayList<IQueryParameterType>();
            params.add(new ReferenceParam("Endpoint/123"));

            args.add(Arguments.of("endpoint", params, organization, true));
        }
        // 7 Organization with one of many endpoints matching
        {
            var organization = new Organization();
            for (int i = 0; i < 4; i++) {
                organization.addEndpoint().setReference("Endpoint/12" + i);
            }

            var params = new ArrayList<IQueryParameterType>();
            params.add(new ReferenceParam("Endpoint/123"));

            args.add(Arguments.of("endpoint", params, organization, true));
        }
        // 8 Organization without a matching endpoint
        {
            var organization = new Organization();
            organization.addEndpoint().setReference("Endpoint/234");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new ReferenceParam("Endpoint/123"));

            args.add(Arguments.of("endpoint", params, organization, false));
        }
        return args;
    }

    static List<Arguments> tokenMatchingParameters() {
        var args = new ArrayList<Arguments>();

        // 1 Measure with status matching
        {
            var measure = new Measure();
            measure.setStatus(PublicationStatus.ACTIVE);

            var params = new ArrayList<IQueryParameterType>();
            params.add(new TokenParam().setValue("active"));

            args.add(Arguments.of("status", params, measure, true));
        }
        // 2 Measure id matching
        {
            var measure = new Measure();
            measure.setId("Measure/abc");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new TokenParam("abc"));

            args.add(Arguments.of("_id", params, measure, true));
        }
        // 3 Measure matching on version
        {
            var measure = new Measure();
            measure.setVersion("1.2.3");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new TokenParam("1.2.3"));

            args.add(Arguments.of("version", params, measure, true));
        }
        // 4 Measure no match
        {
            var measure = new Measure();
            measure.setStatus(PublicationStatus.ACTIVE);

            var params = new ArrayList<IQueryParameterType>();
            params.add(new TokenParam().setValue("INACTIVE"));

            args.add(Arguments.of("status", params, measure, false));
        }
        // 5 Measure with identifier matching system and value
        {
            var measure = new Measure();
            measure.addIdentifier().setSystem("http://system.com").setValue("value1");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new TokenParam().setSystem("http://system.com").setValue("value1"));

            args.add(Arguments.of("identifier", params, measure, true));
        }
        // 6 [system]|[value] needs both (FHIR token search): the system alone is not a match
        {
            var measure = new Measure();
            measure.addIdentifier().setSystem("http://system.com");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new TokenParam().setSystem("http://system.com").setValue("value1"));

            args.add(Arguments.of("identifier", params, measure, false));
        }
        // 7 [system]|[value] needs both: the value alone is not a match
        {
            var measure = new Measure();
            measure.addIdentifier().setValue("value1");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new TokenParam().setSystem("http://system.com").setValue("value1"));

            args.add(Arguments.of("identifier", params, measure, false));
        }
        // 7a Same system, another value: not a match (a conditional create must not find another item's token)
        {
            var measure = new Measure();
            measure.addIdentifier().setSystem("http://system.com").setValue("value2");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new TokenParam().setSystem("http://system.com").setValue("value1"));

            args.add(Arguments.of("identifier", params, measure, false));
        }
        // 7b [value] matches whatever the system
        {
            var measure = new Measure();
            measure.addIdentifier().setSystem("http://system.com").setValue("value1");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new TokenParam().setValue("value1"));

            args.add(Arguments.of("identifier", params, measure, true));
        }
        // 7c [system]| matches on the system
        {
            var measure = new Measure();
            measure.addIdentifier().setSystem("http://system.com").setValue("value1");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new TokenParam().setSystem("http://system.com"));
            var other = new ArrayList<IQueryParameterType>();
            other.add(new TokenParam().setSystem("http://other.com"));

            args.add(Arguments.of("identifier", params, measure, true));
            args.add(Arguments.of("identifier", other, measure, false));
        }
        // 7d |[value] needs an identifier with no system
        {
            var measure = new Measure();
            measure.addIdentifier().setSystem("http://system.com").setValue("value1");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new TokenParam().setSystem("").setValue("value1"));

            args.add(Arguments.of("identifier", params, measure, false));
        }
        // 7e |[value] matches an identifier with no system
        {
            var measure = new Measure();
            measure.addIdentifier().setValue("value1");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new TokenParam().setSystem("").setValue("value1"));

            args.add(Arguments.of("identifier", params, measure, true));
        }
        // TODO - should this even be a valid test or should it return false?
        // 8 Measure matching on empty
        {
            var measure = new Measure();
            measure.addIdentifier().setSystem("http://system.com").setValue("value1");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new TokenParam());

            args.add(Arguments.of("identifier", params, measure, true));
        }
        // An empty value with no system (identifier=) matches no identifier.
        {
            var measure = new Measure();
            measure.addIdentifier().setSystem("http://system.com").setValue("value1");

            var params = new ArrayList<IQueryParameterType>();
            params.add(new TokenParam(null, ""));

            args.add(Arguments.of("identifier", params, measure, false));
        }

        return args;
    }

    /** A Period or dateTime from FHIR strings, so each element keeps its precision. */
    private static Period period(String start, String end) {
        var p = new Period();
        if (start != null) p.setStartElement(new DateTimeType(start));
        if (end != null) p.setEndElement(new DateTimeType(end));
        return p;
    }

    private boolean matches(String search, IBase target) {
        var param = new DateParam(search);
        return resourceMatcher.isMatchDate(param, target);
    }

    @Test
    void isMatchDate_eachPrefix_onRangesAtTheirPrecision() {
        // https://hl7.org/fhir/R4/search.html#prefix: eq, the search range contains the target's;
        // gt/lt, the range above/below the search value overlaps the target's.
        var p = period("2026-01-01", "2026-02-28");
        assertTrue(matches("2026", p));
        assertTrue(matches("eq2026", p));
        assertFalse(matches("2026-01", p));
        assertTrue(matches("ne2026-01", p));
        assertFalse(matches("ne2026", p));
        assertTrue(matches("lt2026-01-15", p));
        assertFalse(matches("lt2026-01-01", p));
        assertTrue(matches("le2026-01-01", p));
        assertFalse(matches("le2025-12-31", p));
        assertTrue(matches("le2026-01-01T10:00:00Z", period("2026-01-01T09:00:00Z", null)));
        assertTrue(matches("gt2026-02-27", p));
        assertFalse(matches("gt2026-02-28", p));
        assertTrue(matches("ge2026-02-28", p));
        assertFalse(matches("ge2026-03-01", p));
        assertTrue(matches("sa2025-12-31", p));
        assertFalse(matches("sa2026-01-01", p));
        assertTrue(matches("eb2026-03-01", p));
        assertFalse(matches("eb2026-02-28", p));
        assertThrows(UnsupportedOperationException.class, () -> matches("ap2026-01-15", p));
        // An open side reaches forever.
        var open = period("2026-01-01", null);
        assertTrue(matches("ge2030-01-01", open));
        assertFalse(matches("eq2026", open));
        assertFalse(matches("eb2030-01-01", open));
        // No value to compare: no match.
        assertFalse(resourceMatcher.isPeriodMatch(new DateParam(), null, null));
    }

    @Test
    void isMatchDate_aDateCoversItsWholeDay() {
        // A Period that ends on the 15th is not after the 15th.
        assertFalse(matches("gt2026-01-15", period("2026-01-14", "2026-01-15T18:00:00Z")));
        // A date-only end covers the whole day.
        assertTrue(matches("ge2026-12-31T10:00:00Z", period("2026-01-01", "2026-12-31")));
        // A day contains the times in it; no prefix is eq.
        var at = new DateTimeType("2026-01-15T10:00:00Z");
        assertTrue(matches("2026-01-15", at));
        assertFalse(matches("2026-01-16", at));
        assertTrue(matches("2026-01", new DateType("2026-01-15")));
        // A Period that only overlaps the day is not contained in it (eq is containment, not overlap).
        assertFalse(matches("eq2026-01-15", period("2026-01-15T10:00:00Z", "2026-01-20")));
        assertTrue(matches("eq2026-01", period("2026-01-15T10:00:00Z", "2026-01-20")));
        // Times are instants.
        var d = createDate("2026-01-15");
        assertTrue(resourceMatcher.isDateMatch(new DateParam(ParamPrefixEnum.EQUAL, d), d));
        assertTrue(resourceMatcher.isPeriodMatch(new DateParam(ParamPrefixEnum.GREATERTHAN, d), null, null));
    }

    @Test
    void isMatchDate_withAnotherTypeThanADateOrPeriod_throws() {
        var param = new DateParam(ParamPrefixEnum.EQUAL, createDate("2026-01-15"));
        assertThrows(UnsupportedOperationException.class, () -> resourceMatcher.isMatchDate(param, new Quantity()));
        assertThrows(UnsupportedOperationException.class, () -> resourceMatcher.isMatchDate(param, new Patient()));
    }

    @Test
    void matches_referenceParameterWithResolveIsType_checksTheReferencedType() {
        // Observation's "patient" parameter is `Observation.subject.where(resolve() is Patient)`.
        // resolve() can't follow a reference in memory, so the type is read from the reference.
        var forPatient = new Observation();
        forPatient.getSubject().setReference("Patient/p1");
        var forGroup = new Observation();
        forGroup.getSubject().setReference("Group/p1");
        var absolute = new Observation();
        absolute.getSubject().setReference("http://example.org/fhir/Patient/p1");

        List<IQueryParameterType> params = List.of(new ReferenceParam("Patient/p1"));

        assertTrue(resourceMatcher.matches("patient", params, forPatient));
        assertFalse(resourceMatcher.matches("patient", params, forGroup));
        assertTrue(resourceMatcher.matches("subject", params, forPatient));
        assertTrue(resourceMatcher.matches(
                "patient", List.of(new ReferenceParam("http://example.org/fhir/Patient/p1")), absolute));
    }

    private static Date createDate(String dateStr) {
        try {
            return formatter.parse(dateStr);
        } catch (ParseException ex) {
            fail(ex);
            return null;
        }
    }

    private static Date createDate(SimpleDateFormat frmtr, String dateStr) {
        try {
            return frmtr.parse(dateStr);
        } catch (ParseException ex) {
            fail(ex);
            return null;
        }
    }

    // -- Reference matching tests for extracted helper methods --

    @Test
    void isMatchReference_withPrimitiveType_matches() {
        var param = new ReferenceParam("Patient/123");
        var primitive = new org.hl7.fhir.r4.model.StringType("Patient/123");
        assertTrue(resourceMatcher.isMatchReference(param, primitive));
    }

    @Test
    void isMatchReference_withPrimitiveType_noMatch() {
        var param = new ReferenceParam("Patient/123");
        var primitive = new org.hl7.fhir.r4.model.StringType("Patient/456");
        assertFalse(resourceMatcher.isMatchReference(param, primitive));
    }

    @Test
    void isMatchReference_withUnsupportedType_throws() {
        var param = new ReferenceParam("test");
        var address = new org.hl7.fhir.r4.model.Address();
        assertThrows(UnsupportedOperationException.class, () -> resourceMatcher.isMatchReference(param, address));
    }

    @Test
    void isMatchReference_withEmptyReference_throws() {
        var param = new ReferenceParam("Patient/123");
        var ref = new org.hl7.fhir.r4.model.Reference();
        assertThrows(UnsupportedOperationException.class, () -> resourceMatcher.isMatchReference(param, ref));
    }

    @Test
    void isMatchReference_withEmbeddedResource_matches() {
        var param = new ReferenceParam("Patient/123");
        var patient = new org.hl7.fhir.r4.model.Patient();
        patient.setId("Patient/123");
        var ref = new org.hl7.fhir.r4.model.Reference();
        ref.setResource(patient);
        assertTrue(resourceMatcher.isMatchReference(param, ref));
    }

    @Test
    void isMatchReference_withEmbeddedResource_noMatch() {
        var param = new ReferenceParam("Patient/123");
        var patient = new org.hl7.fhir.r4.model.Patient();
        patient.setId("Patient/456");
        var ref = new org.hl7.fhir.r4.model.Reference();
        ref.setResource(patient);
        assertFalse(resourceMatcher.isMatchReference(param, ref));
    }

    // -- DSTU3 matcher tests --

    @Test
    void dstu3GetEngineAndContext() {
        var matcher = new ResourceMatcherDSTU3();
        assertNotNull(matcher.getEngine());
        assertEquals(FhirContext.forDstu3Cached(), matcher.getContext());
    }

    @Test
    void dstu3GetDateRangeFromPeriod() {
        var matcher = new ResourceMatcherDSTU3();
        var period = new org.hl7.fhir.dstu3.model.Period();
        period.setStart(new Date());
        period.setEnd(new Date());
        assertNotNull(matcher.getDateRange(period));
    }

    @Test
    void dstu3GetDateRangeFromTimingThrows() {
        var matcher = new ResourceMatcherDSTU3();
        var timing = new org.hl7.fhir.dstu3.model.Timing();
        assertThrows(NotImplementedException.class, () -> matcher.getDateRange(timing));
    }

    @Test
    void periodBounds_keepEachElementsPrecision_inEveryVersion() {
        var dstu3 = new org.hl7.fhir.dstu3.model.Period()
                .setStartElement(new org.hl7.fhir.dstu3.model.DateTimeType("2026-01-01"))
                .setEndElement(new org.hl7.fhir.dstu3.model.DateTimeType("2026-12-31"));
        var r5 = new org.hl7.fhir.r5.model.Period()
                .setStartElement(new org.hl7.fhir.r5.model.DateTimeType("2026-01-01"))
                .setEndElement(new org.hl7.fhir.r5.model.DateTimeType("2026-12-31"));
        var search = new DateParam("ge2026-12-31T10:00:00Z");
        // The date-only end covers all of Dec 31.
        assertTrue(new ResourceMatcherDSTU3().isMatchDate(search, dstu3));
        assertTrue(new ResourceMatcherR5().isMatchDate(search, r5));
        // Anything but a Period falls back to getDateRange, which refuses it.
        var timing = new org.hl7.fhir.r5.model.Timing();
        assertThrows(RuntimeException.class, () -> new ResourceMatcherR5().getPeriodBounds(timing));
        var address = new org.hl7.fhir.dstu3.model.Address();
        assertThrows(UnsupportedOperationException.class, () -> new ResourceMatcherDSTU3().getPeriodBounds(address));
        assertThrows(UnsupportedOperationException.class, () -> resourceMatcher.getPeriodBounds(new Address()));
    }

    @Test
    void dstu3GetDateRangeFromUnsupportedThrows() {
        var matcher = new ResourceMatcherDSTU3();
        var address = new org.hl7.fhir.dstu3.model.Address();
        assertThrows(UnsupportedOperationException.class, () -> matcher.getDateRange(address));
    }

    @Test
    void dstu3GetCodesFromCoding() {
        var matcher = new ResourceMatcherDSTU3();
        var coding = new org.hl7.fhir.dstu3.model.Coding("http://sys", "code1", null);
        assertEquals(1, matcher.getCodes(coding).size());
    }

    @Test
    void dstu3GetCodesFromCodeType() {
        var matcher = new ResourceMatcherDSTU3();
        assertEquals(
                1,
                matcher.getCodes(new org.hl7.fhir.dstu3.model.CodeType("abc")).size());
    }

    @Test
    void dstu3GetCodesFromCodeableConcept() {
        var matcher = new ResourceMatcherDSTU3();
        var cc = new org.hl7.fhir.dstu3.model.CodeableConcept();
        cc.addCoding().setSystem("sys").setCode("c1");
        cc.addCoding().setSystem("sys").setCode("c2");
        assertEquals(2, matcher.getCodes(cc).size());
    }

    @Test
    void dstu3CustomParameters() {
        var matcher = new ResourceMatcherDSTU3();
        assertNotNull(matcher.getPathCache());
        assertNotNull(matcher.getCustomParameters());
        var sp = new RuntimeSearchParam(null, null, "test", null, null, null, null, null, null, null);
        matcher.addCustomParameter(sp);
        assertEquals(1, matcher.getCustomParameters().size());
    }

    // -- R5 matcher tests --

    @Test
    void r5GetEngineAndContext() {
        var matcher = new ResourceMatcherR5();
        assertNotNull(matcher.getEngine());
        assertEquals(FhirContext.forR5Cached(), matcher.getContext());
    }

    @Test
    void r5GetDateRangeFromPeriod() {
        var matcher = new ResourceMatcherR5();
        var period = new org.hl7.fhir.r5.model.Period();
        period.setStart(new Date());
        assertNotNull(matcher.getDateRange(period));
    }

    @Test
    void r5GetDateRangeFromTimingThrows() {
        var matcher = new ResourceMatcherR5();
        var timing = new org.hl7.fhir.r5.model.Timing();
        assertThrows(NotImplementedException.class, () -> matcher.getDateRange(timing));
    }

    @Test
    void r5GetCodesFromCoding() {
        var matcher = new ResourceMatcherR5();
        var r5Coding = new org.hl7.fhir.r5.model.Coding();
        r5Coding.setSystem("http://sys").setCode("c1");
        assertEquals(1, matcher.getCodes(r5Coding).size());
    }

    @Test
    void r5GetCodesFromCodeType() {
        var matcher = new ResourceMatcherR5();
        assertEquals(
                1, matcher.getCodes(new org.hl7.fhir.r5.model.CodeType("xyz")).size());
    }

    @Test
    void r5GetCodesFromCodeableConcept() {
        var matcher = new ResourceMatcherR5();
        var cc = new org.hl7.fhir.r5.model.CodeableConcept();
        cc.addCoding().setSystem("sys").setCode("c1");
        assertEquals(1, matcher.getCodes(cc).size());
    }

    @Test
    void r5CustomParameters() {
        var matcher = new ResourceMatcherR5();
        var sp = new RuntimeSearchParam(null, null, "test", null, null, null, null, null, null, null);
        matcher.addCustomParameter(sp);
        assertEquals(1, matcher.getCustomParameters().size());
    }
}
