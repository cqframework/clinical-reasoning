package org.opencds.cqf.fhir.cr.hapi.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import ca.uhn.fhir.context.FhirVersionEnum;
import java.util.ArrayList;
import java.util.List;
import org.hl7.fhir.instance.model.api.IBaseResource;
import org.hl7.fhir.instance.model.api.IIdType;
import org.hl7.fhir.instance.model.api.IPrimitiveType;
import org.hl7.fhir.r4.model.CanonicalType;
import org.hl7.fhir.r4.model.DataRequirement;
import org.hl7.fhir.r4.model.Library;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.UriType;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.fhir.utility.monad.Either3;

class DataRequirementsHelperTest {
    private static final FhirVersionEnum R4 = FhirVersionEnum.R4;

    private final List<Either3<IPrimitiveType<String>, IIdType, IBaseResource>> requests = new ArrayList<>();

    /** Records each artifact asked for and returns a Library with one data requirement per request. */
    private IBaseResource dataRequirements(Either3<IPrimitiveType<String>, IIdType, IBaseResource> artifact) {
        requests.add(artifact);
        var library = new Library();
        library.getType().addCoding().setCode("module-definition");
        library.addDataRequirement(new DataRequirement().setType("Type" + requests.size()));
        return library;
    }

    @Test
    void oneUrlIsTheSingleArtifactRequest() {
        var result = DataRequirementsHelper.typeLevel(
                R4,
                "Library",
                null,
                null,
                List.of(new UriType("http://example.org/Library/a")),
                null,
                this::dataRequirements);

        assertEquals(1, requests.size());
        assertEquals(
                "http://example.org/Library/a", requests.get(0).leftOrThrow().getValue());
        assertEquals(1, ((Library) result).getDataRequirement().size());
    }

    @Test
    void oneUrlWithAVersionIsCombinedAsBefore() {
        DataRequirementsHelper.typeLevel(
                R4,
                "Library",
                null,
                null,
                List.of(new UriType("http://example.org/Library/a")),
                new StringType("1.0"),
                this::dataRequirements);

        assertEquals(
                "http://example.org/Library/a|1.0",
                requests.get(0).leftOrThrow().getValue());
    }

    @Test
    void canonicalWinsOverUrlAsBefore() {
        DataRequirementsHelper.typeLevel(
                R4,
                "Library",
                null,
                new CanonicalType("http://example.org/Library/b|2.0"),
                List.of(new UriType("http://example.org/Library/a")),
                null,
                this::dataRequirements);

        assertEquals(
                "http://example.org/Library/b|2.0",
                requests.get(0).leftOrThrow().getValue());
    }

    @Test
    void noUrlUsesTheIdAsBefore() {
        DataRequirementsHelper.typeLevel(R4, "Library", new StringType("a"), null, null, null, this::dataRequirements);
        DataRequirementsHelper.typeLevel(
                R4, "Library", new StringType("b"), null, List.of(), null, this::dataRequirements);

        assertEquals("Library/a", requests.get(0).middleOrThrow().getValue());
        assertEquals("Library/b", requests.get(1).middleOrThrow().getValue());
    }

    @Test
    void severalUrlsAreEachRequestedAndAggregated() {
        var result = (Library) DataRequirementsHelper.typeLevel(
                R4,
                "Library",
                null,
                null,
                List.of(new UriType("http://example.org/Library/a"), new UriType("http://example.org/Library/b|1.0")),
                null,
                this::dataRequirements);

        assertEquals(
                List.of("http://example.org/Library/a", "http://example.org/Library/b|1.0"),
                requests.stream().map(r -> r.leftOrThrow().getValue()).toList());
        assertEquals(
                List.of("Type1", "Type2"),
                result.getDataRequirement().stream()
                        .map(DataRequirement::getType)
                        .toList());
        assertEquals("EffectiveDataRequirements", result.getName());
    }

    @Test
    void severalUrlsWithAnArtifactSelectorUseTheFirstUrlAsBefore() {
        // HAPI bound only the first url when the parameter was 0..1
        var urls = List.of(new UriType("http://example.org/Library/a"), new UriType("http://example.org/Library/b"));

        var withVersion = DataRequirementsHelper.typeLevel(
                R4, "Library", null, null, urls, new StringType("1.0"), this::dataRequirements);
        DataRequirementsHelper.typeLevel(
                R4,
                "Library",
                null,
                new CanonicalType("http://example.org/Library/c|2.0"),
                urls,
                null,
                this::dataRequirements);
        DataRequirementsHelper.typeLevel(R4, "Library", new StringType("x"), null, urls, null, this::dataRequirements);

        assertEquals(
                List.of(
                        "http://example.org/Library/a|1.0",
                        "http://example.org/Library/c|2.0",
                        "http://example.org/Library/a"),
                requests.stream().map(r -> r.leftOrThrow().getValue()).toList());
        assertEquals(1, ((Library) withVersion).getDataRequirement().size());
    }

    @Test
    void emptySelectorsDoNotCount() {
        // An id or version element with no value is not a selector
        var urls = List.of(new UriType("http://example.org/Library/a"), new UriType("http://example.org/Library/b"));
        DataRequirementsHelper.typeLevel(
                R4, "Library", new StringType(), null, urls, new StringType(), this::dataRequirements);
        assertEquals(2, requests.size());
    }

    @Test
    void urlsWithoutAValueAreIgnored() {
        var urls = new ArrayList<IPrimitiveType<String>>();
        urls.add(new UriType("http://example.org/Library/a"));
        urls.add(new UriType());
        var result = DataRequirementsHelper.typeLevel(R4, "Library", null, null, urls, null, this::dataRequirements);

        assertEquals(1, requests.size());
        assertSame(Library.class, result.getClass());
    }
}
