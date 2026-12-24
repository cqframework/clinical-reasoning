package org.opencds.cqf.fhir.cr.measure.common;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.cqframework.cql.cql2elm.CqlCompilerException;
import org.cqframework.cql.cql2elm.LibraryManager;
import org.cqframework.cql.cql2elm.model.CompiledLibrary;
import org.hl7.elm.r1.ValueSetDef;
import org.hl7.elm.r1.VersionedIdentifier;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.terminology.TerminologyProvider;
import org.opencds.cqf.cql.engine.terminology.ValueSetInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Static pre-validation pass for measure libraries. Resolves each library, captures fatal compile
 * errors, and walks the compiled ELM ValueSet references to confirm they exist in the terminology
 * provider — all before any per-subject CQL evaluation runs.
 *
 * <p>A library with a fatal compile error or a ValueSet reference that cannot be resolved is reported
 * once and not evaluated. Otherwise it would fail again for every subject, with errors that hide the
 * cause.
 *
 * <p>Hard library-resolution failures (e.g. {@code CqlIncludeException} for a missing CQL source)
 * still propagate to the runtime CQL path so existing throw-based contracts in
 * {@code InvalidMeasureTest} are preserved.
 */
public class MeasureLibraryPreValidator {

    private static final Logger logger = LoggerFactory.getLogger(MeasureLibraryPreValidator.class);
    private static final String EXCEPTION_FOR_LIBRARY_TEMPLATE = "Exception for library: %s, Message: %s";

    private final CqlEngine engine;

    public MeasureLibraryPreValidator(CqlEngine engine) {
        this.engine = engine;
    }

    /**
     * Validate compile-time integrity of each library.
     *
     * @return what is wrong with the libraries that failed, which are not to be evaluated
     */
    public Map<VersionedIdentifier, EvaluationError> validate(Collection<VersionedIdentifier> libraryIds) {

        var libraryManager = engine.getEnvironment().getLibraryManager();
        var terminologyProvider = engine.getEnvironment().getTerminologyProvider();
        var failed = new LinkedHashMap<VersionedIdentifier, EvaluationError>();

        for (var libraryId : libraryIds) {
            findFirstFailure(libraryManager, terminologyProvider, libraryId)
                    .ifPresent(error -> failed.put(libraryId, libraryFailure(libraryId, error)));
        }
        return failed;
    }

    private static Optional<RuntimeException> findFirstFailure(
            LibraryManager libraryManager, TerminologyProvider terminologyProvider, VersionedIdentifier libraryId) {

        var compileErrors = new ArrayList<CqlCompilerException>();
        CompiledLibrary compiled;
        try {
            compiled = libraryManager.resolveLibrary(libraryId, compileErrors);
        } catch (RuntimeException exception) {
            // Hard failures (missing library source, etc.) preserve the existing throw-at-runtime
            // contract for callers that rely on the exception type.
            return Optional.empty();
        }

        var firstCompileError = firstFatalCompileError(compileErrors);
        if (firstCompileError.isPresent()) {
            return firstCompileError;
        }

        return findFirstUnresolvableValueSet(terminologyProvider, compiled);
    }

    private static Optional<RuntimeException> firstFatalCompileError(List<CqlCompilerException> errors) {
        return errors.stream()
                .filter(exception -> exception.getSeverity() == CqlCompilerException.ErrorSeverity.Error)
                .map(RuntimeException.class::cast)
                .findFirst();
    }

    private static Optional<RuntimeException> findFirstUnresolvableValueSet(
            TerminologyProvider terminologyProvider, CompiledLibrary compiled) {

        for (var vsDef : valueSetDefs(compiled)) {
            var info = toValueSetInfo(vsDef);
            if (info != null) {
                try {
                    terminologyProvider.expand(info);
                } catch (RuntimeException e) {
                    return Optional.of(e);
                }
            }
        }
        return Optional.empty();
    }

    private static List<ValueSetDef> valueSetDefs(CompiledLibrary compiled) {
        if (compiled == null || compiled.getLibrary() == null) {
            return List.of();
        }
        var valueSets = compiled.getLibrary().getValueSets();
        return valueSets == null ? List.of() : valueSets.getDef();
    }

    private static ValueSetInfo toValueSetInfo(ValueSetDef vsDef) {
        if (vsDef.getId() == null) {
            return null;
        }
        var info = new ValueSetInfo().withId(vsDef.getId());
        if (vsDef.getVersion() != null) {
            info.setVersion(vsDef.getVersion());
        }
        return info;
    }

    private static EvaluationError libraryFailure(VersionedIdentifier libraryId, RuntimeException error) {
        var formatted = EXCEPTION_FOR_LIBRARY_TEMPLATE.formatted(libraryId.getId(), error.getMessage());
        logger.error(formatted, error);
        return new EvaluationError(EvaluationError.Stage.BIND, null, formatted);
    }
}
