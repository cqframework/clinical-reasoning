package org.opencds.cqf.fhir.cr.measure.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import kotlin.Unit;
import org.cqframework.cql.cql2elm.CqlCompilerException;
import org.cqframework.cql.cql2elm.CqlSemanticException;
import org.cqframework.cql.cql2elm.LibraryManager;
import org.cqframework.cql.cql2elm.model.CompiledLibrary;
import org.hl7.elm.r1.Library;
import org.hl7.elm.r1.ValueSetDef;
import org.hl7.elm.r1.VersionedIdentifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.execution.Environment;
import org.opencds.cqf.cql.engine.terminology.TerminologyProvider;
import org.opencds.cqf.cql.engine.terminology.ValueSetInfo;
import org.opencds.cqf.fhir.cr.measure.common.CqlPlan.PlannedMeasure;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MeasureLibraryPreValidatorTest {

    private static final VersionedIdentifier LIB_A = new VersionedIdentifier().withId("LibA");
    private static final VersionedIdentifier LIB_B = new VersionedIdentifier().withId("LibB");
    private static final VersionedIdentifier LIB_C = new VersionedIdentifier().withId("LibC");

    @Mock
    private CqlEngine engine;

    @Mock
    private Environment environment;

    @Mock
    private LibraryManager libraryManager;

    @Mock
    private TerminologyProvider terminologyProvider;

    private MeasureLibraryPreValidator subject;

    @BeforeEach
    void setUp() {
        when(engine.getEnvironment()).thenReturn(environment);
        when(environment.getLibraryManager()).thenReturn(libraryManager);
        when(environment.getTerminologyProvider()).thenReturn(terminologyProvider);
        subject = new MeasureLibraryPreValidator(engine);
    }

    @Test
    void cleanLibrary_withNoValueSets_passes() {
        when(libraryManager.resolveLibrary(eq(LIB_A), anyList(), any())).thenReturn(compiledWithoutValueSets());

        var failure = subject.failureOf(LIB_A);

        assertNull(failure);
        verify(terminologyProvider, never()).expand(any());
    }

    @Test
    void fatalCompileError_flagsLibraryAndRecordsError() {
        var compileError = new CqlSemanticException(
                "symbol foo not defined", null, CqlCompilerException.ErrorSeverity.Error, null);
        when(libraryManager.resolveLibrary(eq(LIB_A), anyList(), any())).thenAnswer(inv -> {
            List<CqlCompilerException> errors = inv.getArgument(1);
            errors.add(compileError);
            return compiledWithoutValueSets();
        });

        var failure = subject.failureOf(LIB_A);

        assertNotNull(failure);
        assertTrue(failure.text().contains("Exception for library: LibA"));
        assertTrue(failure.text().contains("symbol foo not defined"));
    }

    @Test
    void warningOnlyCompileErrors_doNotFlagLibrary() {
        var warning =
                new CqlSemanticException("deprecated function", null, CqlCompilerException.ErrorSeverity.Warning, null);
        var info = new CqlSemanticException("info note", null, CqlCompilerException.ErrorSeverity.Info, null);
        when(libraryManager.resolveLibrary(eq(LIB_A), anyList(), any())).thenAnswer(inv -> {
            List<CqlCompilerException> errors = inv.getArgument(1);
            errors.add(warning);
            errors.add(info);
            return compiledWithoutValueSets();
        });

        var failure = subject.failureOf(LIB_A);

        assertNull(failure);
    }

    @Test
    void unresolvableValueSet_flagsLibraryAndRecordsError() {
        when(libraryManager.resolveLibrary(eq(LIB_A), anyList(), any()))
                .thenReturn(compiledWithValueSets("http://example.com/ValueSet/missing"));
        when(terminologyProvider.expand(any(ValueSetInfo.class)))
                .thenThrow(
                        new IllegalArgumentException("Unable to locate ValueSet http://example.com/ValueSet/missing"));

        var failure = subject.failureOf(LIB_A);

        assertNotNull(failure);
        assertTrue(failure.text().contains("Exception for library: LibA"));
        assertTrue(failure.text().contains("Unable to locate ValueSet"));
    }

    @Test
    void resolveLibraryThrowing_fallsThroughToRuntime() {
        when(libraryManager.resolveLibrary(eq(LIB_A), anyList(), any()))
                .thenThrow(new IllegalStateException("hard library-resolution failure"));

        var failure = subject.failureOf(LIB_A);

        assertNull(failure);
        verify(terminologyProvider, never()).expand(any());
    }

    @Test
    void firstValueSetFailure_shortCircuitsRemainingChecks() {
        when(libraryManager.resolveLibrary(eq(LIB_A), anyList(), any()))
                .thenReturn(compiledWithValueSets(
                        "http://example.com/ValueSet/missing-1", "http://example.com/ValueSet/missing-2"));
        when(terminologyProvider.expand(any(ValueSetInfo.class)))
                .thenThrow(new IllegalArgumentException(
                        "Unable to locate ValueSet http://example.com/ValueSet/missing-1"));

        var failure = subject.failureOf(LIB_A);

        assertNotNull(failure);
        verify(terminologyProvider).expand(any(ValueSetInfo.class));
    }

    @Test
    void valueSetDefWithNullId_isSkippedNotFailed() {
        var library = new Library();
        var valueSets = new Library.ValueSets();
        valueSets.getDef().add(new ValueSetDef()); // id deliberately left null
        library.setValueSets(valueSets);
        var compiled = new CompiledLibrary();
        compiled.setLibrary(library);
        when(libraryManager.resolveLibrary(eq(LIB_A), anyList(), any())).thenReturn(compiled);

        var failure = subject.failureOf(LIB_A);

        assertNull(failure);
        verify(terminologyProvider, never()).expand(any());
    }

    @Test
    void multipleLibraries_isolation_onlyFailingOneFlagged() {
        var plan = new CqlPlan(
                List.of(
                        new PlannedMeasure(measureDef("A"), "LibA"),
                        new PlannedMeasure(measureDef("B"), "LibB"),
                        new PlannedMeasure(measureDef("C"), "LibC")),
                null,
                "2024-01-01T00:00:00Z",
                null);
        when(libraryManager.resolveLibrary(eq(LIB_A), anyList(), any())).thenReturn(compiledWithoutValueSets());
        when(libraryManager.resolveLibrary(eq(LIB_B), anyList(), any()))
                .thenReturn(compiledWithValueSets("http://example.com/ValueSet/b-missing"));
        when(libraryManager.resolveLibrary(eq(LIB_C), anyList(), any())).thenReturn(compiledWithoutValueSets());
        when(terminologyProvider.expand(any(ValueSetInfo.class)))
                .thenThrow(new IllegalArgumentException(
                        "Unable to locate ValueSet http://example.com/ValueSet/b-missing"));

        // Without subjects there is only what concerns none of them
        var session = new MeasureSession(
                plan,
                engine,
                Collections.nCopies(3, null),
                List.of(new LibraryGroup(List.of(LIB_A, LIB_B, LIB_C), Map.of(), (libraries, subjectId) -> fail())));

        var seen = new ArrayList<SubjectCql>();
        session.evaluateEach(
                List.of(),
                cql -> {
                    seen.add(cql);
                    return Unit.INSTANCE;
                },
                used -> Unit.INSTANCE);
        assertEquals(1, seen.size());
        assertNull(seen.get(0).subjectId());
        // Only B receives an error; A and C remain untouched.
        var measures = seen.get(0).measures();
        assertEquals(List.of(), measures.get(0).errors());
        assertEquals(List.of(), measures.get(2).errors());
        var errorsForB = measures.get(1).errors();
        assertEquals(1, errorsForB.size());
        assertTrue(errorsForB.get(0).text().contains("Unable to locate ValueSet"));
    }

    private static MeasureDef measureDef(String id) {
        return MeasureDef.fromIdAndUrl("Measure/" + id, "http://example.com/Measure/" + id);
    }

    private static CompiledLibrary compiledWithoutValueSets() {
        var compiled = new CompiledLibrary();
        compiled.setLibrary(new Library());
        return compiled;
    }

    private static CompiledLibrary compiledWithValueSets(String... urls) {
        var library = new Library();
        var valueSets = new Library.ValueSets();
        for (var url : urls) {
            valueSets.getDef().add(new ValueSetDef().withId(url));
        }
        library.setValueSets(valueSets);
        var compiled = new CompiledLibrary();
        compiled.setLibrary(library);
        return compiled;
    }
}
