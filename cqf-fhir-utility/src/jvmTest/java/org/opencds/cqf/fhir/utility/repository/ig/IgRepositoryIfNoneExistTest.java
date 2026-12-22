package org.opencds.cqf.fhir.utility.repository.ig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import ca.uhn.fhir.rest.server.exceptions.PreconditionFailedException;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.IdType;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.Observation;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.RiskAssessment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.opencds.cqf.fhir.test.Resources;
import org.opencds.cqf.fhir.utility.search.Searches.SearchBuilder;

/** Conditional create (If-None-Exist) and transaction-response statuses. */
class IgRepositoryIfNoneExistTest {

    private static final String TOKEN_SYSTEM = "urn:example:client-token";

    @TempDir
    Path tempDir;

    private IgRepository repository;

    @BeforeEach
    void setup() throws URISyntaxException, IOException, ClassNotFoundException {
        Resources.copyFromJar("/sampleIgs/flat", tempDir);
        repository = new IgRepository(FhirContext.forR4Cached(), tempDir);
    }

    private static Library library(String id, String token) {
        var lib = new Library();
        lib.setId(id);
        lib.addIdentifier().setSystem(TOKEN_SYSTEM).setValue(token);
        return lib;
    }

    private static String ifNoneExist(String token) {
        return "identifier=" + TOKEN_SYSTEM + "|" + token;
    }

    private static Map<String, String> header(String query) {
        var headers = new HashMap<String, String>();
        headers.put("If-None-Exist", query);
        return headers;
    }

    private int countWithToken(String token) {
        return repository
                .search(
                        Bundle.class,
                        Library.class,
                        new SearchBuilder()
                                .withTokenParam("identifier", token, TOKEN_SYSTEM)
                                .build())
                .getEntry()
                .size();
    }

    private static Bundle postTransaction(Library resource, String ifNoneExist) {
        var tx = new Bundle().setType(Bundle.BundleType.TRANSACTION);
        tx.addEntry()
                .setResource(resource)
                .getRequest()
                .setMethod(Bundle.HTTPVerb.POST)
                .setUrl("Library")
                .setIfNoneExist(ifNoneExist);
        return tx;
    }

    @Test
    void create_withIfNoneExist_returnsTheEarlierCopy() {
        var first = repository.create(library("ine-1", "t1"), header(ifNoneExist("t1")));
        var again = repository.create(library("ine-2", "t1"), header(ifNoneExist("t1")));

        assertTrue(first.getCreated());
        assertFalse(again.getCreated());
        assertEquals("ine-1", again.getId().getIdPart());
        assertEquals(1, countWithToken("t1"));
    }

    @Test
    void create_withIfNoneExist_createsWhenTheTokenIsNew() {
        repository.create(library("ine-a", "a"), header(ifNoneExist("a")));
        // Same system, another value: a new resource, not the first one.
        var other = repository.create(library("ine-b", "b"), header(ifNoneExist("b")));

        assertTrue(other.getCreated());
        assertEquals("ine-b", other.getId().getIdPart());
    }

    @Test
    void create_withIfNoneExistMatchingMoreThanOne_is412() {
        repository.create(library("dup-1", "dup"), Collections.emptyMap());
        repository.create(library("dup-2", "dup"), Collections.emptyMap());

        assertThrows(
                PreconditionFailedException.class,
                () -> repository.create(library("dup-3", "dup"), header(ifNoneExist("dup"))));
    }

    @Test
    void create_withIfNoneExistOnAnUnknownParameter_isRejected() {
        assertThrows(
                InvalidRequestException.class, () -> repository.create(library("bad", "x"), header("no-such-param=1")));
    }

    @Test
    void create_withIfNoneExist_onStringUriDateAndReferenceParameters_findsTheEarlierCopy() {
        var lib = new Library();
        lib.setId("by-fields");
        lib.setName("ByFields");
        lib.setUrl("http://example.org/Library/by-fields");
        lib.setDate(new java.util.GregorianCalendar(2026, java.util.Calendar.JANUARY, 15).getTime());
        var first = repository.create(lib, header("name=ByFields"));
        for (var query : List.of(
                "name=ByFields",
                "url=http%3A%2F%2Fexample.org%2FLibrary%2Fby-fields",
                "date=2026-01-15",
                "Library?name=ByFields&date=2026-01-15")) {
            var again = repository.create(lib.copy().setIdElement(new IdType("Library", "other")), header(query));
            assertEquals(first.getId().getIdPart(), again.getId().getIdPart(), query);
            assertFalse(again.getCreated(), query);
        }

        var obs = new Observation();
        obs.setId("obs-1");
        obs.setSubject(new Reference("Patient/p1"));
        var firstObs = repository.create(obs, header("subject=Patient/p1"));
        var againObs = repository.create(
                obs.copy().setIdElement(new IdType("Observation", "obs-2")), header("subject=Patient/p1"));
        assertEquals(firstObs.getId().getIdPart(), againObs.getId().getIdPart());
    }

    @Test
    void create_withIfNoneExistOnAParameterTheMatcherCannotCompare_isRejected() {
        var risk = new RiskAssessment();
        risk.setId("r1");
        var e = assertThrows(InvalidRequestException.class, () -> repository.create(risk, header("probability=0.5")));
        assertTrue(e.getMessage().contains("number"), e.getMessage());
    }

    @Test
    void transactionPost_withIfNoneExist_createsOnceThenFinds() {
        var first = repository.transaction(postTransaction(library(null, "tx1"), ifNoneExist("tx1")), Map.of());
        var again = repository.transaction(postTransaction(library(null, "tx1"), ifNoneExist("tx1")), Map.of());
        var other = repository.transaction(postTransaction(library(null, "tx2"), ifNoneExist("tx2")), Map.of());

        var r1 = first.getEntryFirstRep().getResponse();
        var r2 = again.getEntryFirstRep().getResponse();
        var r3 = other.getEntryFirstRep().getResponse();
        assertEquals("201 Created", r1.getStatus());
        assertEquals("200 OK", r2.getStatus());
        assertTrue(r1.getLocation().startsWith("Library/"), r1.getLocation());
        assertEquals(r1.getLocation(), r2.getLocation());
        assertEquals("201 Created", r3.getStatus());
        assertNotEquals(r1.getLocation(), r3.getLocation());
        assertEquals(1, countWithToken("tx1"));
    }

    @Test
    void transactionPutAndDelete_carryAStatus() {
        var put = new Bundle().setType(Bundle.BundleType.TRANSACTION);
        put.addEntry()
                .setResource(library("st-1", "st"))
                .getRequest()
                .setMethod(Bundle.HTTPVerb.PUT)
                .setUrl("Library/st-1");
        assertEquals(
                "200 OK",
                repository
                        .transaction(put, Map.of())
                        .getEntryFirstRep()
                        .getResponse()
                        .getStatus());

        var delete = new Bundle().setType(Bundle.BundleType.TRANSACTION);
        delete.addEntry().getRequest().setMethod(Bundle.HTTPVerb.DELETE).setUrl("Library/st-1");
        assertEquals(
                "204 No Content",
                repository
                        .transaction(delete, Map.of())
                        .getEntryFirstRep()
                        .getResponse()
                        .getStatus());
    }
}
