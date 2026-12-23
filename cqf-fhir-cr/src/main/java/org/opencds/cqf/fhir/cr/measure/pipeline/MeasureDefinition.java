package org.opencds.cqf.fhir.cr.measure.pipeline;

import jakarta.annotation.Nullable;
import java.io.Serializable;
import java.util.List;
import java.util.function.Function;
import org.hl7.fhir.instance.model.api.IIdType;
import org.opencds.cqf.fhir.cr.measure.MeasureStratifierType;
import org.opencds.cqf.fhir.cr.measure.common.CodeDef;
import org.opencds.cqf.fhir.cr.measure.common.ConceptDef;
import org.opencds.cqf.fhir.cr.measure.common.ContinuousVariableObservationAggregateMethod;
import org.opencds.cqf.fhir.cr.measure.common.GroupDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasureDef;
import org.opencds.cqf.fhir.cr.measure.common.MeasurePopulationType;
import org.opencds.cqf.fhir.cr.measure.common.MeasureScoring;
import org.opencds.cqf.fhir.cr.measure.common.PopulationDef;
import org.opencds.cqf.fhir.cr.measure.common.SdeDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierComponentDef;
import org.opencds.cqf.fhir.cr.measure.common.StratifierDef;
import org.opencds.cqf.fhir.cr.measure.common.SupportingEvidenceDef;

/**
 * What a measure defines, without any results: immutable, and serializable so that it can be sent to
 * the processes that evaluate members. A {@link MeasureDef} made from it holds one member's results,
 * or those of a summary.
 */
public record MeasureDefinition(
        IIdType id, @Nullable String url, @Nullable String version, List<Group> groups, List<Sde> sdes)
        implements Serializable {

    public record Group(
            @Nullable String id,
            @Nullable ConceptDef code,
            @Nullable MeasureScoring scoring,
            boolean hasOwnImprovementNotation,
            @Nullable CodeDef improvementNotation,
            CodeDef basis,
            List<Population> populations,
            List<Stratifier> stratifiers)
            implements Serializable {

        boolean isBooleanBasis() {
            return basis.code().equals("boolean");
        }
    }

    public record Population(
            @Nullable String id,
            @Nullable ConceptDef code,
            MeasurePopulationType type,
            @Nullable String expression,
            CodeDef basis,
            @Nullable String criteriaReference,
            @Nullable ContinuousVariableObservationAggregateMethod aggregateMethod,
            List<SupportingEvidence> supportingEvidence)
            implements Serializable {

        PopulationDef toDef() {
            return new PopulationDef(
                    id,
                    code,
                    type,
                    expression,
                    basis,
                    criteriaReference,
                    aggregateMethod,
                    supportingEvidence.stream().map(SupportingEvidence::toDef).toList());
        }
    }

    public record SupportingEvidence(
            String expression,
            String systemUrl,
            @Nullable String description,
            String name,
            @Nullable String language,
            @Nullable ConceptDef code)
            implements Serializable {

        SupportingEvidenceDef toDef() {
            return new SupportingEvidenceDef(expression, systemUrl, description, name, language, code);
        }
    }

    public record Stratifier(
            @Nullable String id,
            @Nullable ConceptDef code,
            @Nullable String expression,
            MeasureStratifierType type,
            List<Component> components)
            implements Serializable {

        StratifierDef toDef() {
            return new StratifierDef(
                    id,
                    code,
                    expression,
                    type,
                    components.stream()
                            .map(c -> new StratifierComponentDef(c.id(), c.code(), c.expression()))
                            .toList());
        }
    }

    public record Component(
            @Nullable String id,
            @Nullable ConceptDef code,
            @Nullable String expression) implements Serializable {}

    public record Sde(
            @Nullable String id,
            @Nullable ConceptDef code,
            @Nullable String expression,
            @Nullable String description) implements Serializable {}

    public static MeasureDefinition of(MeasureDef def) {
        return new MeasureDefinition(
                def.idType(),
                def.url(),
                def.version(),
                def.groups().stream().map(MeasureDefinition::groupOf).toList(),
                def.sdes().stream()
                        .map(s -> new Sde(s.id(), s.code(), s.expression(), s.description()))
                        .toList());
    }

    private static Group groupOf(GroupDef def) {
        return new Group(
                def.id(),
                def.code(),
                def.measureScoring(),
                def.isGroupImprovementNotation(),
                def.getImprovementNotation(),
                def.getPopulationBasis(),
                def.populations().stream().map(MeasureDefinition::populationOf).toList(),
                def.stratifiers().stream().map(MeasureDefinition::stratifierOf).toList());
    }

    private static Population populationOf(PopulationDef def) {
        var evidence = def.getSupportingEvidenceDefs();
        return new Population(
                def.id(),
                def.code(),
                def.type(),
                def.expression(),
                def.getPopulationBasis(),
                def.getCriteriaReference(),
                def.getAggregateMethod(),
                evidence == null
                        ? List.of()
                        : evidence.stream()
                                .map(e -> new SupportingEvidence(
                                        e.getExpression(),
                                        e.getSystemUrl(),
                                        e.getExpressionDescription(),
                                        e.getName(),
                                        e.getExpressionLanguage(),
                                        e.getCode()))
                                .toList());
    }

    private static Stratifier stratifierOf(StratifierDef def) {
        return new Stratifier(
                def.id(),
                def.code(),
                def.expression(),
                def.getStratifierType(),
                def.components().stream()
                        .map(c -> new Component(c.id(), c.code(), c.expression()))
                        .toList());
    }

    /** A def with no results yet. */
    MeasureDef newDef() {
        return newDef(groups.stream()
                .map(group -> newGroupDef(group, Population::toDef))
                .toList());
    }

    MeasureDef newDef(List<GroupDef> groupDefs) {
        return new MeasureDef(
                id,
                url,
                version,
                groupDefs,
                sdes.stream()
                        .map(s -> new SdeDef(s.id(), s.code(), s.expression(), s.description()))
                        .toList());
    }

    static GroupDef newGroupDef(Group group, Function<Population, PopulationDef> populations) {
        return new GroupDef(
                group.id(),
                group.code(),
                group.stratifiers().stream().map(Stratifier::toDef).toList(),
                group.populations().stream().map(populations).toList(),
                group.scoring(),
                group.hasOwnImprovementNotation(),
                group.improvementNotation(),
                group.basis());
    }
}
