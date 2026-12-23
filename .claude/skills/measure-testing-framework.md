# Measure & MultiMeasure Integration Testing Framework

## Overview

This project has a fluent Given/When/Then testing framework for measure evaluation integration tests. There are two entry points:

- **`Measure`** (`cqf-fhir-cr/src/test/java/org/opencds/cqf/fhir/cr/measure/r4/Measure.java`): Single-measure evaluation tests
- **`MultiMeasure`** (`cqf-fhir-cr/src/test/java/org/opencds/cqf/fhir/cr/measure/r4/MultiMeasure.java`): Multi-measure evaluation tests

Both use a **Given/When/Then** BDD pattern with fluent **Selected*** assertion classes for the two last stages of the pipeline (see `measure-report-scoring.md`):
- **`SelectedScoredMeasure`**: the `ScoredMeasure`, which is the same for every FHIR version
- **`selected/report/`**: the MeasureReport that was written from it

## Architecture

### Entry Points

```
Measure.given()          -> Measure.Given -> Measure.When -> Measure.Then
MultiMeasure.given()     -> MultiMeasure.Given -> MultiMeasure.When -> MultiMeasure.Then
```

### Core Base Types (defined in Measure.java)

```java
// Generic parent interface for navigating back up the fluent chain
public interface ChildOf<T> { T up(); }

// Generic interface for getting the wrapped value
public interface SelectedOf<T> { T value(); }

// Base class all Selected* classes extend - wraps a value with parent navigation
public static class Selected<T, P> implements SelectedOf<T>, ChildOf<P> {
    protected final P parent;
    protected final T value;
}

// Functional interfaces for custom validation/selection
public interface Validator<T> { void validate(T value); }
public interface Selector<T, S> { T select(S from); }
```

### Results

An evaluation gives a `ScoredReport<R>`: a `ScoredMeasure` with the report written from it. `Measure` has one, and `MultiMeasure` has a list of them besides the `Parameters` that the operation returns.

## Given Phase - Test Setup

### Measure.Given

```java
Measure.given()
    .repositoryFor("MinimalMeasureEvaluation")  // Load IgRepository from test resources path
    .repository(customRepo)                     // Or supply a custom IRepository
    .evaluationOptions(options)                 // Override MeasureEvaluationOptions
```

- Default options: in-memory filtering, naive valueset expansion
- Repository path resolves to: `src/test/resources/org/opencds/cqf/fhir/cr/measure/r4/{repositoryPath}`

### MultiMeasure.Given

```java
MultiMeasure.given()
    .repositoryFor("MinimalMeasureEvaluation")
    .repository(customRepo)
    .evaluationOptions(options)
    .serverBase("http://custom-server")         // MultiMeasure-only: custom server base
```

## When Phase - Configure & Execute Evaluation

### Measure.When

```java
.when()
    .measureId("ProportionBooleanAllPopulations")   // Measure resource ID
    .periodStart("2024-01-01")                       // ISO date string
    .periodEnd("2024-12-31")                         // ISO date string
    .subject("Patient/patient-9")                    // Optional: individual subject
    .reportType("population")                        // Optional: population|individual|subject-list
    .additionalData(bundle)                          // Optional: additional Bundle data
    .parameters(params)                              // Optional: Parameters resource
    .practitioner("Practitioner/1")                  // Optional: practitioner reference
    .productLine("HMO")                              // Optional: product line
    .evaluate()                                      // Execute the evaluation (returns When)
```

### MultiMeasure.When

```java
.when()
    .measureId("MeasureA")                           // Add measure by ID (can call multiple times)
    .measureId("MeasureB")
    .measureUrl("http://example.com/Measure/X")      // Or by canonical URL
    .measureIdentifier("test123")                    // Or by identifier
    .periodStart("2024-01-01")
    .periodEnd("2024-12-31")
    .subject("Patient/patient-1")
    .reportType("population")
    .additionalData(bundle)
    .parameters(params)
    .productLine("HMO")
    .reporter("Organization/1")                      // MultiMeasure-only: reporter reference
    .evaluate()
```

## Then Phase - Assertions

### Measure.Then

The `Then` class provides two assertion pathways:

```java
.then()
    // Assertions on the version-neutral result
    .scored()       // -> SelectedScoredMeasure<Then>
        ...
    .up()           // Back to Then

    // Assertions on the FHIR MeasureReport
    .report()       // -> SelectedMeasureReport
        ...
    .up()           // Back to Then

    // Backward-compatible shortcuts (delegate to report()):
    .firstGroup()
    .group("id")
    .hasGroupCount(1)
    .hasMeasureVersion("1.0")
    .hasEvaluatedResourceCount(5)
    // ... many more delegating methods
```

### MultiMeasure.Then

```java
.then()
    // Assertions on the version-neutral results, one for each report
    .hasScoredCount(3)
    .firstScored()                                     // -> SelectedScoredMeasure<Then>
        ...
    .up()
    .scored("http://example.com/Measure/X")            // The first one for a measure
        ...
    .up()

    // Assertions on Parameters with bundled MeasureReports
    .report()       // -> MultiMeasure.SelectedReport
        .hasBundleCount(1)
        .hasMeasureReportCount(3)
        .hasMeasureReportCountPerUrl(2, "http://...")
        ...

    // Backward-compatible shortcuts:
    .hasBundleCount(1)
    .hasMeasureReportCount(3)
    .measureReport("http://example.com/Measure/X")    // -> MultiMeasure.SelectedMeasureReport
    .measureReport("http://...", "Patient/1")          // By URL + subject
    .getFirstMeasureReport()                           // -> MultiMeasure.SelectedMeasureReport
```

## R4 Selected Report Hierarchy

All classes in `selected/report/` extend `Measure.Selected<T, P>`.

### SelectedMeasureReport
**Package**: `org.opencds.cqf.fhir.cr.measure.r4.selected.report`
**Wraps**: `MeasureReport`
**Parent**: `Measure.Then`

Key methods:
```java
// Navigation
.firstGroup()                              -> SelectedMeasureReportGroup
.group("groupId")                          -> SelectedMeasureReportGroup
.group(0)                                  -> SelectedMeasureReportGroup (by index)
.evaluatedResource("Patient/1")            -> SelectedMeasureReportReference
.extension("supplementalDataId")           -> SelectedMeasureReportExtension
.extensionByValueReference("Encounter/1")  -> SelectedMeasureReportExtension
.containedByValue("M")                     -> SelectedMeasureReportContained
.containedByCoding("M")                    -> SelectedMeasureReportContained

// Assertions (all return self for chaining)
.hasGroupCount(1)
.hasStatus(MeasureReportStatus.COMPLETE)
.hasMeasureUrl("http://...")
.hasMeasureVersion("1.0")
.hasEvaluatedResourceCount(5)
.evaluatedResourceHasNoDuplicateReferences()
.hasContainedResourceCount(3)
.hasContainedResource(predicate)
.hasContainedOperationOutcome()
.hasContainedOperationOutcomeMsg("expected error")
.hasReportType("Summary")
.hasSubjectReference("Patient/1")
.hasPatientReference("Patient/1")
.hasPeriodStart(date)
.hasPeriodEnd(date)
.hasEmptySubject()
.hasMeasureReportDate()
.hasMeasureReportPeriod()
.hasNoReportLevelImprovementNotation()
.hasReportLevelImprovementNotation()
.improvementNotationCode("increase")
.hasImprovementNotation("increase")
.hasExtension("url", count)
.containedObservationsHaveMatchingExtension()
.subjectResultsValidation()
.subjectResultsHaveResourceType("Patient")
.containedListHasCorrectResourceType("Patient")
.passes(validator)
.logReportJson()                           // Logs JSON to SLF4J logger
```

### SelectedMeasureReportGroup
**Wraps**: `MeasureReportGroupComponent`
**Parent**: `SelectedMeasureReport`

```java
// Navigation
.population("numerator")                   -> SelectedMeasureReportPopulation
.populationId("pop-id")                    -> SelectedMeasureReportPopulation
.firstPopulation()                         -> SelectedMeasureReportPopulation
.firstStratifier()                         -> SelectedMeasureReportStratifier
.stratifierById("strat-id")               -> SelectedMeasureReportStratifier

// Assertions
.hasScore("0.75")
.hasMeasureScore(true)
.hasPopulationCount(4)
.hasStratifierCount(2)
.hasImprovementNotationExt("increase")
.hasNoImprovementNotationExt()
.hasDateOfCompliance()
```

### SelectedMeasureReportPopulation
**Wraps**: `MeasureReportGroupPopulationComponent`
**Parent**: `SelectedMeasureReportGroup`

```java
.hasCount(10)
.hasCode(MeasurePopulationType.NUMERATOR)
.hasSubjectResults()
.hasAggregationResultsExtensionValue(42.5)
.hasNoAggregationResultsExtensionValue()
.hasAggregateMethodExtension(ContinuousVariableObservationAggregateMethod.SUM)
.hasNoAggregateMethodExtension()
.hasCriteriaReferenceExtension("numerator-pop-id")  // With cross-validation
.hasNoCriteriaReferenceExtension()
.assertNoSupportingEvidence()
.getPopulationExtension("EvidenceName")    -> SelectedMeasureReportPopulationExt
.passes(validator)
```

### SelectedMeasureReportPopulationExt
**Wraps**: `Extension` (supporting evidence)
**Parent**: `SelectedMeasureReportPopulation`

Supports scalar, list, tuple, null, and empty list value assertions:
```java
// Metadata
.hasName("MyEvidence")
.hasDescription("Description text")
.hasCode(codeableConcept)

// Scalar values
.hasBooleanValue(true)
.hasIntegerValue(42)
.hasStringValue("hello")
.hasDecimalValue(3.14)
.hasResourceIdValue("Patient/1")
.hasPeriodValue(start, end)

// List values (repeated "value" slices)
.hasListBooleanItem(true)
.hasListIntegerItem(42)
.hasListStringItem("hello")
.hasListDecimalItem(3.14)
.hasListResourceIdItem("Patient/1")
.hasListPeriodItem(start, end)

// Tuple assertions (nested field extensions)
.hasTupleBoolean("fieldName", true)
.hasTupleInteger("fieldName", 42)
.hasTupleString("fieldName", "value")
.hasTupleDecimal("fieldName", 3.14)
.hasTupleResourceId("fieldName", "Patient/1")
.hasTuplePeriod("fieldName", period)
.hasTupleListStringItem("fieldName", "item")
.hasTupleListIntegerItem("fieldName", 42)
.hasTupleListBooleanItem("fieldName", true)
.hasTupleListResourceIdItem("fieldName", "id")

// Special result types
.hasNullResult()       // data-absent-reason=unknown
.hasEmptyListResult()  // cqf-isEmptyList=true
```

### SelectedMeasureReportStratifier
**Wraps**: `MeasureReportGroupStratifierComponent`
**Parent**: `SelectedMeasureReportGroup`

```java
// Navigation
.firstStratum()                            -> SelectedMeasureReportStratum
.stratum("male")                           -> SelectedMeasureReportStratum (by text value)
.stratum(codeableConcept)                  -> SelectedMeasureReportStratum (by CodeableConcept)
.stratumByText("male")                     -> SelectedMeasureReportStratum
.stratumByPosition(1)                      -> SelectedMeasureReportStratum (1-based)
.stratumByComponentValueText("value")      -> SelectedMeasureReportStratum
.stratumByComponentCodeText("code")        -> SelectedMeasureReportStratum

// Assertions
.hasStratumCount(4)
.hasStratum("male")
.hasCodeText("Gender")
```

### SelectedMeasureReportStratum
**Wraps**: `StratifierGroupComponent`
**Parent**: `SelectedMeasureReportStratifier`

```java
// Navigation
.firstPopulation()                         -> SelectedMeasureReportStratumPopulation
.population("numerator")                   -> SelectedMeasureReportStratumPopulation
.populationId("pop-id")                    -> SelectedMeasureReportStratumPopulation
.firstStratumComponent()                   -> SelectedMeasureReportStratumComponent
.stratumComponent(0)                       -> SelectedMeasureReportStratumComponent (by index)
.stratumComponentWithCodeText("Age")       -> SelectedMeasureReportStratumComponent

// Assertions
.hasScore("0.5")
.hasValue("male")
.hasPopulationCount(4)
.hasComponentStratifierCount(2)
```

### SelectedMeasureReportStratumPopulation
**Wraps**: `StratifierGroupPopulationComponent`
**Parent**: `SelectedMeasureReportStratum`

```java
.hasCount(5)
.hasCode(MeasurePopulationType.NUMERATOR)
.hasStratumPopulationSubjectResults()
.hasNoStratumPopulationSubjectResults()
```

### SelectedMeasureReportStratumComponent
**Wraps**: `StratifierGroupComponentComponent`
**Parent**: `SelectedMeasureReportStratum`

```java
.hasCodeText("Gender")
.hasValueText("male")
```

### SelectedMeasureReportReference
**Wraps**: `Reference`
**Parent**: `SelectedMeasureReport`

```java
.hasPopulations("numerator", "denominator")
.referenceHasExtension("numerator")
.hasEvaluatedResourceReferenceCount(3)
.hasNoDuplicateExtensions()
```

### SelectedMeasureReportContained
**Wraps**: `Resource`
**Parent**: `SelectedMeasureReport`

```java
.observationHasExtensionUrl()
.observationHasSDECoding()
.observationHasCode("gender")
.observationCount(5)
```

### SelectedMeasureReportExtension
**Wraps**: `Extension`
**Parent**: `SelectedMeasureReport`

```java
.extensionHasSDEUrl()
.extensionHasSDEId("sde-race")
```

## SelectedScoredMeasure

`cqf-fhir-cr/src/test/java/org/opencds/cqf/fhir/cr/measure/SelectedScoredMeasure.java`, for R4 and DSTU3. All its parts are nested records with `value()` and `up()`.

```java
.scored()                                  -> SelectedScoredMeasure
    .hasNoErrors()  .hasErrors(1)  .hasError("part of the message")
    .hasUndeclaredEvidence("Expression")   // With SupportingEvidenceMode.ALL_EXPRESSIONS
    .hasNoUndeclaredEvidence("Expression")  .hasNoUndeclaredEvidence()
    .firstGroup()  .group(0)               -> SelectedGroup

// SelectedGroup
.hasScore(0.75)  .hasNullScore()
.population("numerator")  .population(MeasurePopulationType.NUMERATOR)
.populationById("id")  .firstPopulation()  -> SelectedPopulation
.stratifierById("id")  .firstStratifier()  -> SelectedStratifier

// SelectedStratifier
.hasStratumCount(2)
.firstStratum()  .stratumByValue("male")   -> SelectedStratum

// SelectedStratum
.hasScore(0.5)  .hasNullScore()
.population(MeasurePopulationType.NUMERATOR)  .populationById("id")  .firstPopulation()

// SelectedPopulation, of a group or a stratum
.hasCount(10)  .hasSubjects("Patient/1")  .hasType(...)  .hasCode("numerator")
.hasAggregationResult(12.5)  .hasNoAggregationResult()
.hasAggregateMethod(...)  .hasAggregateMethodNA()
.hasCriteriaReference("id")  .hasNoCriteriaReference()
.hasEvidence("Expression")  .hasNoEvidence()
```

## MultiMeasure-Specific Selected Classes (inline in MultiMeasure.java)

MultiMeasure has its own Selected classes for MeasureReport-level assertions that differ from the standalone `selected/report/` classes:

### MultiMeasure.SelectedReport
**Wraps**: `Parameters` (containing bundled MeasureReports)

```java
.hasBundleCount(1)
.hasMeasureReportCount(3)
.hasMeasureReportCountPerUrl(2, "http://...")
.measureReport("http://example.com/Measure/X")     -> MultiMeasure.SelectedMeasureReport
.measureReport("http://...", "Patient/1")           -> MultiMeasure.SelectedMeasureReport
.getFirstMeasureReport()                            -> MultiMeasure.SelectedMeasureReport
.getSecondMeasureReport()                           -> MultiMeasure.SelectedMeasureReport
```

### MultiMeasure.SelectedMeasureReport
**Wraps**: `MeasureReport`
**Parent**: `MultiMeasure.SelectedReport`

```java
// Navigation
.firstGroup()                              -> MultiMeasure.SelectedGroup
.group("id")                               -> MultiMeasure.SelectedGroup
.evaluatedResource("Patient/1")            -> MultiMeasure.SelectedReference

// Assertions
.measureReportMatches("http://...")
.measureReportSubjectMatches("Patient/1")
.measureReportTypeIndividual()
.hasMeasure("http://...")
.hasEvaluatedResourceCount(5)
.hasMeasureReportStatus(MeasureReportStatus.COMPLETE)
.hasContainedOperationOutcome()
.hasContainedOperationOutcomeMsg("error msg")
.hasMeasureVersion("1.0")
.hasContainedResourceCount(3)
.hasContainedResource(predicate)
.hasExtension("url", count)
.hasSubjectReference("Patient/1")
.hasReportType("Summary")
.hasReporter("Organization/1")
.hasPeriodStart(date)
.hasPeriodEnd(date)
```

### MultiMeasure.SelectedGroup / SelectedPopulation / SelectedStratifier / SelectedStratum / SelectedStratumPopulation

These mirror the `selected/report/` hierarchy but are defined inline in `MultiMeasure.java` with simpler implementations.

## DSTU3 Support

`dstu3/Measure.java` has the same Given/When/Then, with `.scored()` as for R4 and `.measureReport()` for the report.

## MeasureValidationUtils

**Package**: `org.opencds.cqf.fhir.cr.measure.r4`

Static helper methods used by both `selected/report/` classes and `MultiMeasure` inline classes:

```java
MeasureValidationUtils.validateGroupScore(group, "0.75")      // BigDecimal or String
MeasureValidationUtils.validatePopulation(population, 10)
MeasureValidationUtils.validateStratumScore(stratum, "0.5")
MeasureValidationUtils.validateStratifier(stratifier, "male", "numerator", 5)
MeasureValidationUtils.validateEvaluatedResourceExtension(refs, "Patient/1")
```

## Typical Test Pattern

### Single Measure Test

```java
private static final Given GIVEN = Measure.given().repositoryFor("MeasureTest");

@Test
void proportionBooleanPopulation() {
    GIVEN.when()
        .measureId("ProportionBooleanAllPopulations")
        .evaluate()
    .then()
        .scored()
            .hasNoErrors()
            .firstGroup()
                .population("initial-population").hasCount(10).up()
                .population("denominator").hasCount(10).up()
                .population("numerator").hasCount(2).up()
                .hasScore(0.3333333333333333)
            .up()
        .up()
        .report()
            .firstGroup()
                .population("initial-population").hasCount(10).up()
                .population("denominator").hasCount(10).up()
                .population("numerator").hasCount(2).up()
                .hasScore("0.3333333333333333")  // String for FHIR BigDecimal
            .up()
        .report();
}
```

### Multi-Measure Test

```java
private static final MultiMeasure.Given GIVEN = MultiMeasure.given().repositoryFor("MinimalMeasureEvaluation");

@Test
void multiMeasurePopulation() {
    GIVEN.when()
        .measureId("MeasureA")
        .measureId("MeasureB")
        .periodStart("2024-01-01")
        .periodEnd("2024-12-31")
        .reportType("population")
        .evaluate()
    .then()
        .hasBundleCount(1)
        .hasMeasureReportCount(2)
        .hasScoredCount(2)
        .firstScored().hasNoErrors().up()
        .measureReport("http://example.com/Measure/MeasureA")
            .hasReportType("Summary")
            .firstGroup()
                .population("numerator").hasCount(7).up()
                .hasScore("0.75")
            .up()
        .up();
}
```

## Key Differences: scored() vs report()

| Aspect | `.scored()` (ScoredMeasure) | `.report()` (MeasureReport) |
|--------|----------------------|---------------------------|
| **Stage** | Result of the core | Written by a version's report builder |
| **Score type** | `Double` (`hasScore(0.75)`) | `String` (`hasScore("0.75")`) |
| **Null score** | `hasNullScore()` | `hasMeasureScore(false)` |
| **Errors** | `hasNoErrors()`, `hasError("msg")` | `hasContainedOperationOutcome()` |

## File Locations

```
cqf-fhir-cr/src/test/java/org/opencds/cqf/fhir/cr/measure/
  SelectedScoredMeasure.java                  # ScoredMeasure assertions, for all versions
  ArchitectureTest.java                       # Keeps the stages apart
  r4/
    Measure.java                              # Single-measure Given/When/Then + base types
    MultiMeasure.java                         # Multi-measure Given/When/Then + inline Selected classes
    MeasureValidationUtils.java               # Static validation helpers
    selected/
      report/
        SelectedMeasureReport.java            # MeasureReport assertions
        SelectedMeasureReportGroup.java       # Group assertions
        SelectedMeasureReportPopulation.java  # Population assertions
        SelectedMeasureReportPopulationExt.java   # Supporting evidence extension assertions
        SelectedMeasureReportStratifier.java  # Stratifier assertions
        SelectedMeasureReportStratum.java     # Stratum assertions
        SelectedMeasureReportStratumPopulation.java  # Stratum population assertions
        SelectedMeasureReportStratumComponent.java   # Stratum component assertions
        SelectedMeasureReportReference.java   # Evaluated resource reference assertions
        SelectedMeasureReportContained.java   # Contained resource assertions
        SelectedMeasureReportExtension.java   # SDE extension assertions
  dstu3/
    Measure.java                              # DSTU3 Given/When/Then
  pipeline/
    TestMeasure.java                          # A measure with made-up CQL results, for tests of single stages
```

## Conventions When Writing New Tests

1. **Use `Measure.given()` for single-measure tests**, `MultiMeasure.given()` for multi-measure tests
2. **Assert on `scored()` for what is calculated**, and on `report()` for how it is written
3. **Use `up()` to navigate back** to the parent in the fluent chain
4. **Score types differ**: `Double` for `scored()`, `String` for `report()`
5. **To test a rule, not a whole measure**, use `TestMeasure` instead of a new CQL library and patients
6. **Share Given instances** as `private static final Given` fields in test classes
7. **Repository path** is relative to `src/test/resources/org/opencds/cqf/fhir/cr/measure/r4/`
8. **Test class naming**: `Measure*Test.java` or `MultiMeasureServiceTest.java`
9. **Suppress warnings**: `@SuppressWarnings({"squid:S2699", "squid:S5960", "squid:S1135"})` is standard
10. **JUnit 5 only**: Use `@Test` from `org.junit.jupiter.api.Test`
