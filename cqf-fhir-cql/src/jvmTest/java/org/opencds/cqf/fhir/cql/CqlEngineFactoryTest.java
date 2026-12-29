package org.opencds.cqf.fhir.cql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.context.FhirVersionEnum;
import ca.uhn.fhir.repository.IRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.cqframework.cql.cql2elm.StringLibrarySourceProvider;
import org.hl7.elm.r1.VersionedIdentifier;
import org.hl7.fhir.r4.model.Encounter;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Reference;
import org.junit.jupiter.api.Test;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.runtime.Value;
import org.opencds.cqf.cql.engine.terminology.TerminologyProvider;
import org.opencds.cqf.fhir.cql.engine.retrieve.RetrieveCachingDataProvider;
import org.opencds.cqf.fhir.utility.repository.InMemoryFhirRepository;

class CqlEngineFactoryTest {

    private static final String CQL = """
            library Counts
            using FHIR version '4.0.1'
            context Patient
            define "First": Count([Encounter])
            define "Second": Count([Encounter])
            """;

    private final EvaluationSettings settings = EvaluationSettings.getDefault()
            .withLibrarySourceProviders(new ArrayList<>(List.of(new StringLibrarySourceProvider(List.of(CQL)))));

    @Test
    void enginesShareKnowledgeButNotData() {
        var knowledge = KnowledgeEnvironment.forRepository(member("empty", 0), settings);
        var members = Map.of("one", member("one", 1), "three", member("three", 3));
        var factory = new CqlEngineFactory(
                knowledge,
                subject -> source(members.get(subject.getId()), knowledge).forSubject(subject));

        var one = factory.engineFor(new Subject("Patient", "one"));
        var three = factory.engineFor(new Subject("Patient", "three"));
        assertEquals("one", one.getState().getContextValues().get("Patient"));

        assertNotSame(one, three);
        assertSame(
                one.getEnvironment().getLibraryManager(), three.getEnvironment().getLibraryManager());
        assertEquals("1", evaluate(one, "one"));
        assertEquals("3", evaluate(three, "three"));
        assertEquals("1", evaluate(one, "one"));
    }

    @Test
    void cachedRetrievesAreSharedWithinASubjectAndNotBetweenSubjects() {
        var repository = member("one", 1);
        addMember(repository, "three", 3);
        var retrieves = new ArrayList<String>();
        var knowledge = KnowledgeEnvironment.forRepository(repository, settings);
        var factory = new CqlEngineFactory(
                knowledge,
                source(repository, knowledge),
                List.of(inner -> new RecordingDataProvider(inner, retrieves), RetrieveCachingDataProvider::new));
        var engine = factory.engineFor(null);

        assertEquals("1", evaluate(engine, "one"));
        assertEquals(List.of("Encounter/one"), encounters(retrieves), "both expressions use one retrieve");

        assertEquals("3", evaluate(engine, "three"));
        assertEquals("1", evaluate(engine, "one"));
        assertEquals(List.of("Encounter/one", "Encounter/three", "Encounter/one"), encounters(retrieves));
    }

    @Test
    void knowledgeCanComeFromInjectedPartsWithoutARepository() {
        TerminologyProvider terminology = mock(TerminologyProvider.class);
        var knowledge = KnowledgeEnvironment.builder(FhirVersionEnum.R4)
                .librarySource(new StringLibrarySourceProvider(List.of(CQL)))
                .terminology(terminology)
                .build();
        var engine = new CqlEngineFactory(knowledge, source(member("one", 1), knowledge)).engineFor(null);

        assertSame(terminology, engine.getEnvironment().getTerminologyProvider());
        assertEquals("1", evaluate(engine, "one"));
        var builder = KnowledgeEnvironment.builder(FhirVersionEnum.R4);
        assertThrows(IllegalStateException.class, builder::build, "terminology must come from somewhere");
    }

    private SubjectDataSource source(IRepository repository, KnowledgeEnvironment knowledge) {
        return SubjectDataSource.forRepository(
                repository, knowledge.getTerminologyProvider(), settings.getRetrieveSettings());
    }

    private static List<String> encounters(List<String> retrieves) {
        return retrieves.stream().filter(r -> r.startsWith("Encounter/")).toList();
    }

    private static String evaluate(CqlEngine engine, String patientId) {
        var results = engine.evaluate(params -> {
                    params.library(new VersionedIdentifier().withId("Counts"), library -> kotlin.Unit.INSTANCE);
                    params.setContextParameter(new kotlin.Pair<>("Patient", patientId));
                    return kotlin.Unit.INSTANCE;
                })
                .getOnlyResultOrThrow();
        Value first = results.get("First").getValue();
        assertEquals(first, results.get("Second").getValue());
        return first.toString();
    }

    private static InMemoryFhirRepository member(String id, int encounters) {
        var repository = new InMemoryFhirRepository(FhirContext.forR4Cached());
        addMember(repository, id, encounters);
        return repository;
    }

    private static void addMember(InMemoryFhirRepository repository, String id, int encounters) {
        repository.update((Patient) new Patient().setId("Patient/" + id));
        for (int i = 0; i < encounters; i++) {
            var encounter = new Encounter().setSubject(new Reference("Patient/" + id));
            encounter.setId("Encounter/" + id + "-" + i);
            repository.update(encounter);
        }
    }
}
