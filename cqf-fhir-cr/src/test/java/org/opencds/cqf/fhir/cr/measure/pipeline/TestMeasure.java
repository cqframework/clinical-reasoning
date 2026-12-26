package org.opencds.cqf.fhir.cr.measure.pipeline;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.hl7.fhir.r4.model.Encounter;
import org.hl7.fhir.r4.model.IdType;
import org.opencds.cqf.fhir.cr.measure.MeasureStratifierType;
import org.opencds.cqf.fhir.cr.measure.common.CheckedMeasure;
import org.opencds.cqf.fhir.cr.measure.common.CodeDef;
import org.opencds.cqf.fhir.cr.measure.common.ContinuousVariableObservationAggregateMethod;
import org.opencds.cqf.fhir.cr.measure.common.CqlEvaluationResult;
import org.opencds.cqf.fhir.cr.measure.common.CqlExpressionValue;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.ItemFunctions;
import org.opencds.cqf.fhir.cr.measure.common.MeasureChecks;
import org.opencds.cqf.fhir.cr.measure.common.MeasureCql;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureEvalType;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring;
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.SdeDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierComponentDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef;
import org.opencds.cqf.fhir.cr.measure.common.SubjectCql;
import org.opencds.cqf.fhir.cr.measure.common.SubjectCqlSource;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceMode;
import org.opencds.cqf.fhir.cr.measure.r4.R4MeasureVersion;

/**
 * A measure of one group, and what CQL returned for some members. {@link #score} takes them through
 * the pipeline. Every population's expression is named after its code.
 */
final class TestMeasure {

    private final MeasureScoring scoring;
    private final CodeDef basis;
    private String improvement = "increase";
    private final List<PopulationDef> populations = new ArrayList<>();
    private final List<StratifierDef> stratifiers = new ArrayList<>();
    private final List<SdeDef> sdes = new ArrayList<>();
    private final Map<String, Member> members = new LinkedHashMap<>();

    /** The item of a boolean basis, for {@link Member#observed}. */
    static final Object WHOLE_MEMBER = "the member";

    /** Each call of a function, with the item. */
    final List<String> called = new ArrayList<>();

    TestMeasure(MeasureScoring scoring, String basis) {
        this.scoring = scoring;
        this.basis = new CodeDef(null, basis);
    }

    static Encounter encounter(String id) {
        var encounter = new Encounter();
        encounter.setId(new IdType("Encounter", id));
        return encounter;
    }

    TestMeasure improvesWhen(String notation) {
        this.improvement = notation;
        return this;
    }

    TestMeasure populations(MeasurePopulationType... types) {
        for (var type : types) {
            populations.add(new PopulationDef(type.toCode(), null, type, type.toCode(), basis, null, null, List.of()));
        }
        return this;
    }

    /** An observation of the items in a population, with the id and expression {@code observe-<population>}. */
    TestMeasure observation(MeasurePopulationType of, ContinuousVariableObservationAggregateMethod method) {
        var name = "observe-" + of.toCode();
        populations.add(new PopulationDef(
                name, null, MeasurePopulationType.MEASUREOBSERVATION, name, basis, of.toCode(), method, List.of()));
        return this;
    }

    TestMeasure stratifier(String... componentExpressions) {
        var components = Arrays.stream(componentExpressions)
                .map(expression -> new StratifierComponentDef(expression, null, expression))
                .toList();
        stratifiers.add(new StratifierDef(
                "stratifier",
                null,
                null,
                basis.code().equals("boolean") ? MeasureStratifierType.VALUE : MeasureStratifierType.NON_SUBJECT_VALUE,
                components));
        return this;
    }

    TestMeasure criteriaStratifier(String expression) {
        stratifiers.add(new StratifierDef("stratifier", null, expression, MeasureStratifierType.CRITERIA, List.of()));
        return this;
    }

    TestMeasure sde(String expression) {
        sdes.add(new SdeDef(expression, null, expression));
        return this;
    }

    /** What CQL returned for one member. */
    final class Member {
        private final List<CqlExpressionValue> results = new ArrayList<>();
        private final Map<String, Map<Object, Object>> functions = new HashMap<>();

        private Member(String id) {
            members.put("Patient/" + id, this);
            returned("Patient", "the subject " + id);
        }

        Member returned(String expression, Object value) {
            results.add(CqlExpressionValue.ofRaw(expression, value, null));
            return this;
        }

        /** What a function returns, as an item and its value in turn. It fails for any other item. */
        Member function(String name, Object... itemsAndValues) {
            var byItem = new LinkedHashMap<Object, Object>();
            for (int i = 0; i < itemsAndValues.length; i += 2) {
                byItem.put(keyOf(itemsAndValues[i]), itemsAndValues[i + 1]);
            }
            functions.put(name, byItem);
            return this;
        }

        private static Object keyOf(Object item) {
            // Separate instances can be the same resource, as a repository can return them
            return item instanceof Encounter encounter
                    ? encounter.getIdElement().getIdPart()
                    : item;
        }

        private ItemFunctions functions() {
            return new ItemFunctions() {
                @Override
                public boolean isFunction(String expression) {
                    return functions.containsKey(expression);
                }

                @Override
                public CqlExpressionValue call(String function, Object item) {
                    var key = item == null ? WHOLE_MEMBER : keyOf(item);
                    called.add(function + " " + key);
                    if (!functions.get(function).containsKey(key)) {
                        throw new IllegalStateException("%s failed for %s".formatted(function, key));
                    }
                    return CqlExpressionValue.ofRaw(
                            function, functions.get(function).get(key), null);
                }
            };
        }

        Member returned(MeasurePopulationType population, Object value) {
            return returned(population.toCode(), value);
        }

        /** That the criteria of these populations were true, and of all others false. */
        Member in(MeasurePopulationType... types) {
            for (var population : populations) {
                if (population.type() != MeasurePopulationType.MEASUREOBSERVATION) {
                    returned(population.type(), List.of(types).contains(population.type()));
                }
            }
            return this;
        }

        /** What the observation function returns for items of a population. */
        Member observed(MeasurePopulationType population, Map<?, Double> observations) {
            var itemsAndValues = new ArrayList<>();
            observations.forEach((item, value) -> {
                itemsAndValues.add(item);
                itemsAndValues.add(new org.opencds.cqf.cql.engine.runtime.String(value.toString()));
            });
            return function("observe-" + population.toCode(), itemsAndValues.toArray());
        }

        Member and(String id) {
            return new Member(id);
        }

        ScoredMeasure score() {
            return TestMeasure.this.score(MeasureEvalType.POPULATION);
        }
    }

    Member member(String id) {
        return new Member(id);
    }

    MeasureDef definition() {
        var group = new GroupDef(
                "group",
                null,
                stratifiers,
                populations,
                scoring,
                true,
                improvement == null ? null : new CodeDef(null, improvement),
                basis);
        return new MeasureDef(
                new IdType("Measure", "m"), "http://example.com/Measure/m", null, null, List.of(group), sdes);
    }

    /** The first report's scores. */
    ScoredMeasure score(MeasureEvalType evalType) {
        return all(evalType).get(0);
    }

    List<ScoredMeasure> all(MeasureEvalType evalType) {
        var scored = new ArrayList<ScoredMeasure>();
        new MeasurePipeline(new Returned(), evalType, SupportingEvidenceMode.OFF, new R4MeasureVersion().model())
                .evaluate(members.keySet(), (subjectId, measures) -> scored.addAll(measures));
        return scored;
    }

    /** What CQL returned for each member, in place of an engine. */
    private final class Returned implements SubjectCqlSource {
        @Override
        public List<CheckedMeasure> check() {
            return List.of(new MeasureChecks(new R4MeasureVersion().model()).check(definition(), null));
        }

        @Override
        public <T> T evaluate(String subjectId, List<CheckedMeasure> measures, Function<SubjectCql, T> use) {
            var member = members.get(subjectId);
            var cql = new MeasureCql(new CqlEvaluationResult(member.results), List.of(), member.functions());
            return use.apply(new SubjectCql(subjectId, List.of(measures.get(0).isUsable() ? cql : MeasureCql.NONE)));
        }
    }
}
