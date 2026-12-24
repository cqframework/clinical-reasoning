package org.opencds.cqf.fhir.cr.measure.common;

import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import kotlin.Unit;
import org.hl7.elm.r1.FunctionDef;
import org.hl7.elm.r1.Library;
import org.hl7.elm.r1.VersionedIdentifier;
import org.opencds.cqf.cql.engine.execution.CqlEngine;
import org.opencds.cqf.cql.engine.execution.EvaluationFunctionRef;
import org.opencds.cqf.cql.engine.execution.EvaluationParams.Builder;
import org.opencds.cqf.cql.engine.execution.ExpressionResult;
import org.opencds.cqf.cql.engine.execution.Libraries;
import org.opencds.cqf.cql.engine.runtime.Value;

/** Calls the functions of one library, for the subject whose context the engine is in. */
final class LibraryFunctions implements ItemFunctions {

    /** Stands in for the argument of a function called without one. */
    private static final Object NO_ARGUMENT = new Object();

    private final CqlEngine engine;
    private final VersionedIdentifier identifier;
    private final Library library;
    private final Map<String, Value> parameters;

    // Function name -> item -> result. An item is often in several populations, and measures can share a
    // function. Keyed by reference because hashing a CQL value walks the whole resource.
    private final Map<String, Map<Object, CqlExpressionValue>> results = new HashMap<>();

    /**
     * @param library what the identifier stands for
     * @param parameters to change to before a call, if the engine may have others by then
     */
    LibraryFunctions(CqlEngine engine, VersionedIdentifier identifier, Library library, Map<String, Value> parameters) {
        this.engine = engine;
        this.identifier = identifier;
        this.library = library;
        this.parameters = parameters;
    }

    @Override
    public boolean isFunction(String expression) {
        return Libraries.resolveExpressionRef(expression, library) instanceof FunctionDef;
    }

    @Override
    public CqlExpressionValue call(String function, @Nullable Object item) {
        var byItem = results.computeIfAbsent(function, k -> new IdentityHashMap<>());
        var key = item == null ? NO_ARGUMENT : item;
        var previous = byItem.get(key);
        if (previous != null) {
            return previous;
        }
        try {
            // CQL arguments must be a valid CQL Value
            var result = CqlExpressionValue.of(
                    function, evaluate(function, item instanceof Value value ? List.of(value) : List.of()));
            byItem.put(key, result);
            return result;
        } catch (RuntimeException e) {
            throw new InvalidRequestException("CQL Exception while evaluating function: %s".formatted(function), e);
        }
    }

    private ExpressionResult evaluate(String function, List<Value> arguments) {
        var functionRef = new EvaluationFunctionRef(function, null, arguments);
        var params = new Builder();
        params.library(identifier, builder -> {
            builder.expressions(functionRef);
            return Unit.INSTANCE;
        });
        params.setParameters(parameters);
        // Another time would change Now(), and make the engine drop what it has cached for this subject
        params.setEvaluationDateTime(engine.getState().getEvaluationZonedDateTime());
        return engine.evaluate(params.build()).getOnlyResultOrThrow().get(functionRef);
    }
}
