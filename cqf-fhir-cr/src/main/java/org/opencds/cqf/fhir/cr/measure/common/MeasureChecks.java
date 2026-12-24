package org.opencds.cqf.fhir.cr.measure.common;

import static org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType.MEASUREOBSERVATION;

import ca.uhn.fhir.rest.server.exceptions.InternalErrorException;
import ca.uhn.fhir.rest.server.exceptions.InvalidRequestException;
import jakarta.annotation.Nullable;
import java.util.ArrayList;
import java.util.Set;
import org.apache.commons.lang3.StringUtils;
import org.cqframework.cql.cql2elm.CqlCompilerException;
import org.cqframework.cql.cql2elm.tracking.Trackable;
import org.hl7.cql.model.ChoiceType;
import org.hl7.cql.model.DataType;
import org.hl7.cql.model.SimpleType;
import org.hl7.elm.r1.ExpressionDef;
import org.hl7.elm.r1.FunctionDef;
import org.hl7.elm.r1.Library;
import org.hl7.elm.r1.ValueSetDef;
import org.hl7.elm.r1.VersionedIdentifier;
import org.opencds.cqf.cql.engine.execution.Environment;
import org.opencds.cqf.cql.engine.execution.Libraries;
import org.opencds.cqf.cql.engine.terminology.ValueSetInfo;
import org.opencds.cqf.fhir.cr.measure.common.EvaluationError.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Everything about a measure and its library that can be found out without a subject. Whatever fails here
 * would fail in the same way for each of them, so the measure is reported once and not evaluated.
 */
public final class MeasureChecks {

    private static final Logger logger = LoggerFactory.getLogger(MeasureChecks.class);

    private final ResultTypes types;

    public MeasureChecks(FhirModel model) {
        this.types = new ResultTypes(model);
    }

    /**
     * Whether the library compiles, and its value sets can be expanded. Otherwise every subject would
     * fail, with errors that hide the cause.
     *
     * @return what is wrong, or null. A library that cannot be found is left for its evaluation to
     *     report, whose callers rely on the type of the exception.
     */
    @Nullable
    EvaluationError checkLibrary(VersionedIdentifier library, Environment environment) {
        var compileErrors = new ArrayList<CqlCompilerException>();
        Library elm;
        try {
            elm = environment
                    .getLibraryManager()
                    .resolveLibrary(library, compileErrors)
                    .getLibrary();
        } catch (RuntimeException e) {
            return null;
        }
        try {
            for (var error : compileErrors) {
                if (error.getSeverity() == CqlCompilerException.ErrorSeverity.Error) {
                    throw error;
                }
            }
            if (elm != null && elm.getValueSets() != null) {
                for (ValueSetDef valueSet : elm.getValueSets().getDef()) {
                    if (valueSet.getId() != null) {
                        var info = new ValueSetInfo().withId(valueSet.getId());
                        info.setVersion(valueSet.getVersion());
                        environment.getTerminologyProvider().expand(info);
                    }
                }
            }
            return null;
        } catch (RuntimeException e) {
            return error("Exception for library: %s, Message: %s".formatted(library.getId(), e.getMessage()), e);
        }
    }

    /** @param library compiled, or null if there is none and only the measure can be checked */
    public CheckedMeasure check(MeasureDef measure, @Nullable Library library) {
        try {
            for (var group : measure.groups()) {
                if (group.measureScoring() != null) {
                    ScoringPopulations.check(group);
                }
                checkObservations(measure, group);
                if (library != null) {
                    checkPopulations(group, library);
                    checkFunctions(measure, group, library);
                    checkTypes(measure, group, library);
                }
            }
            if (library != null) {
                measure.sdes().forEach(sde -> checkSupplementalData(sde, library));
            }
            return new CheckedMeasure(measure, null);
        } catch (RuntimeException e) {
            return new CheckedMeasure(
                    measure,
                    error("Exception for measure: %s, Message: %s".formatted(measure.url(), e.getMessage()), e));
        }
    }

    private static EvaluationError error(String message, RuntimeException cause) {
        logger.error(message, cause);
        return new EvaluationError(Stage.BIND, null, message);
    }

    private static void checkObservations(MeasureDef measure, GroupDef group) {
        var observations = group.getPopulationDefs(MEASUREOBSERVATION);
        for (var observation : observations) {
            if (observation.getCriteriaReference() == null) {
                throw new InternalErrorException(
                        "PopulationDef criteria reference is missing for continuous variable observation for measure: %s"
                                .formatted(measure.url()));
            }
        }
        if (group.measureScoring() == MeasureScoring.RATIO && !observations.isEmpty() && observations.size() != 2) {
            throw new InvalidRequestException(
                    "Ratio Continuous Variable requires 2 Measure Observations defined, you have: %s"
                            .formatted(observations.size()));
        }
        if (group.measureScoring() == MeasureScoring.CONTINUOUSVARIABLE) {
            group.getSingle(MEASUREOBSERVATION);
        }
    }

    /** Whether expressions are functions where the measure needs them to be, and only there. */
    private static void checkFunctions(MeasureDef measure, GroupDef group, Library library) {
        for (var observation : group.getPopulationDefs(MEASUREOBSERVATION)) {
            checkObservationFunction(group, observation.expression(), library);
        }
        for (var stratifier : group.stratifiers()) {
            if (stratifier.isCriteriaStratifier()) {
                checkNotFunction(measure, stratifier.expression(), "CRITERIA", library);
                continue;
            }
            for (var component : stratifier.components()) {
                if (stratifier.isNonSubjectValueStratifier()) {
                    // A function of an item, or else an expression for the subject and so for all of its items
                    checkExists(measure, component.expression(), library);
                } else {
                    checkNotFunction(measure, component.expression(), "VALUE (subject-based)", library);
                }
            }
        }
    }

    private static void checkObservationFunction(GroupDef group, String expression, Library library) {
        if (!(Libraries.resolveExpressionRef(expression, library) instanceof FunctionDef function)) {
            throw new InvalidRequestException(
                    "Measure observation %s does not reference a function definition".formatted(expression));
        }
        // An observation of the subject as a whole has no parameter
        if (!group.isBooleanBasis() && function.getOperand().isEmpty()) {
            throw new InternalErrorException(
                    "Measure observation criteria expression: %s is missing a function parameter matching the population-basis"
                            .formatted(expression));
        }
        var declared = Trackable.INSTANCE.getResultType(function);
        if (declared != null && !canBeObservation(declared)) {
            throw new InvalidRequestException(
                    "continuous variable observation CQL \"%s\" function result must be of type String or Integer but is declared as: %s"
                            .formatted(function.getName(), declared));
        }
    }

    private static boolean canBeObservation(DataType type) {
        if (type instanceof ChoiceType choice) {
            return choice.getTypes().stream().anyMatch(MeasureChecks::canBeObservation);
        }
        return type instanceof SimpleType simple
                && Set.of("System.Any", "System.String", "System.Integer").contains(simple.getName());
    }

    private static void checkExists(MeasureDef measure, String expression, Library library) {
        if (StringUtils.isEmpty(expression)) {
            throw new InternalErrorException(
                    "StratifierDef component expression is missing for measure: %s.".formatted(measure.url()));
        }
        try {
            Libraries.resolveExpressionRef(expression, library);
        } catch (RuntimeException e) {
            throw new StratifierExpressionNotFoundException(expression, measure.url(), e);
        }
    }

    private static void checkNotFunction(
            MeasureDef measure, String expression, String stratifierType, Library library) {
        if (StringUtils.isNotBlank(expression)
                && Libraries.resolveExpressionRef(expression, library) instanceof FunctionDef) {
            throw new InvalidRequestException(
                    ("%s stratifier expression '%s' must NOT be a CQL function definition for measure: %s. "
                                    + "Only NON_SUBJECT_VALUE stratifiers (non-boolean population basis with component criteria) "
                                    + "should use CQL function definitions.")
                            .formatted(stratifierType, expression, measure.url()));
        }
    }

    /** Otherwise nobody would count in such a population, which looks like a result. */
    private static void checkPopulations(GroupDef group, Library library) {
        for (var population : group.populations()) {
            if (population.type() == MEASUREOBSERVATION) {
                continue;
            }
            var expression = population.expression();
            if (StringUtils.isBlank(expression)) {
                throw new InvalidRequestException("Population '%s' has no criteria expression"
                        .formatted(population.type().toCode()));
            }
            if (findExpression(expression, library) == null) {
                throw new InvalidRequestException(
                        "Population '%s' uses the expression '%s', which its library does not define"
                                .formatted(population.type().toCode(), expression));
            }
        }
    }

    /** Whether the types that CQL declares can be those that the measure needs. */
    private void checkTypes(MeasureDef measure, GroupDef group, Library library) {
        for (var population : group.populations()) {
            var declared = declaredType(population.expression(), library);
            if (declared != null) {
                types.checkDeclaredItems(measure.url(), group, population, declared);
            }
        }
        for (var stratifier : group.stratifiers()) {
            if (stratifier.isCriteriaStratifier()) {
                var declared = declaredType(stratifier.expression(), library);
                if (declared != null) {
                    types.checkDeclaredCriteria(measure.url(), group, stratifier, declared);
                }
                continue;
            }
            for (var component : stratifier.components()) {
                var declared = declaredType(component.expression(), library);
                if (declared != null) {
                    types.checkDeclaredValue(measure.url(), group, stratifier, component, declared);
                }
            }
        }
    }

    private static void checkSupplementalData(SdeDef sde, Library library) {
        if (findExpression(sde.expression(), library) == null) {
            throw new ExpressionResultNotFoundException("SDE", sde.expression());
        }
    }

    /** @return null if there is no such expression, or it is a function */
    @Nullable
    private static DataType declaredType(@Nullable String expression, Library library) {
        var found = findExpression(expression, library);
        return found == null ? null : Trackable.INSTANCE.getResultType(found);
    }

    @Nullable
    private static ExpressionDef findExpression(@Nullable String expression, Library library) {
        return library.getStatements() == null
                ? null
                : library.getStatements().getDef().stream()
                        .filter(def -> !(def instanceof FunctionDef)
                                && def.getName() != null
                                && def.getName().equals(expression))
                        .findFirst()
                        .orElse(null);
    }
}
