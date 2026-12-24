# Measure Evaluation Pipeline and Scoring

## Overview

Measure evaluation is a flow of data in one direction. Nothing is written back to an earlier stage.

```
Measure ─ R4/Dstu3MeasureDefBuilder ─> MeasureDef                               (FHIR version -> neutral)

members ─ CQL ─> results ─ membership ─ functions ─> rows ─┬─ individuals ─────────┬─ MeasureScorer ─> ScoredMeasure
          └──────────── one member's turn ──────────────┘  └─ aggregate (─ merge) ─┘

ScoredMeasure ─ R4/Dstu3MeasureReportBuilder ─> MeasureReport                   (neutral -> FHIR version)
```

- A batch of members is the only input. One member is a batch of one, and a single report is `MeasureReports.first`.
- A member has one turn, in which the engine is in its context. Functions are called after membership, for the items that count. Only rows are left of it.
- A member is a reference to a resource of any type, not only a patient.
- An individual report is an early exit: its member's rows are scored without the rows of any other member.
- Only the two ends know a FHIR version. `measure/common` and `measure/pipeline` do not.
- `ArchitectureTest` fails the build when these rules are broken.

## Where does a change belong?

| Change | Stage |
|---|---|
| Something new in the Measure resource | Def builders, and a field of the (immutable) definition |
| Which populations an item counts in | `SubjectMembership` |
| Which observations count | `SubjectMembership.itemsToObserve` |
| What a function is called for | `GroupFunctions` |
| Which stratum an item is in | `Stratification` |
| How values are compared or shown | `FhirValues` |
| Anything about more than one member | `MeasureAccumulator`, including `merge` |
| Scores | `MeasureScorer`, with the arithmetic in `MeasureScoreCalculator` |
| How a report shows something | Report builder of each FHIR version |

Do not:
- add results or setters to `MeasureDef`, `GroupDef`, `PopulationDef`, `StratifierDef` or `SdeDef`
- keep CQL values or FHIR resources in rows or totals
- count, compare or score in a report builder
- add an option that turns membership or scoring off. To see what CQL returned, observe it with `MemberResults.onEach`, or report supporting evidence (`SupportingEvidenceMode`).

## Types (`cqf-fhir-cr/.../measure/pipeline/`)

| Type | Role |
|---|---|
| `EvaluationPlan` | The measures to evaluate and the kind of report. Made once for a run |
| `MemberResults` | Gives each member its turn, with its CQL results (`SubjectCql`) |
| `MemberEvaluator`, `GroupEvaluation`, `GroupFunctions`, `Stratification` | One member's CQL results to rows |
| `SubjectResult`, `MeasureResult` | One member's rows |
| `IndividualDetails` | Evidence and evaluated resources, kept apart from the rows. Only for individual reports |
| `MeasureAccumulator`, `ObservationTotals` | Totals. `merge` combines parts of a cohort in any order |
| `MeasureScorer` | Totals to a `ScoredMeasure` |
| `ScoredMeasure` | Everything that a report says. Immutable |
| `MeasurePipeline` | Connects the stages |
| `MeasureReports`, `ScoredReport` | Has the report builder of a FHIR version write each `ScoredMeasure` |

## Scores

| `MeasureScoring` | Score | Stratum score |
|---|---|---|
| PROPORTION, RATIO | (n - nx) / (d - dx - dex) | n / d |
| RATIO with observations | numerator aggregate / denominator aggregate | The same, for the stratum's observations |
| CONTINUOUSVARIABLE | Aggregate of the observations | The same, for the stratum's observations |
| COHORT | None | None |

A cohort's score comes from its totals, never from the scores of members or parts. For proportions and ratios with observations, the group score is adapted to a "decrease" improvement notation.

## Extensions on group and stratum populations

| Constant in `MeasureConstants` | Purpose |
|---|---|
| `EXT_CQFM_AGGREGATE_METHOD_URL` | Aggregate method (sum, avg, min, max, median, count) |
| `EXT_AGGREGATION_METHOD_RESULT` | `ScoredMeasure.Population.observationTotal` |
| `EXT_CQFM_CRITERIA_REFERENCE` | The population that a measure observation is about |

## Tests

- `pipeline/MemberEvaluatorTest`, `pipeline/MeasureScorerTest`: use `TestMeasure` to say what CQL returned for some members, and check the `ScoredMeasure`
- `pipeline/FhirValuesTest`: keys and text of values for each FHIR version
- `r4/SubjectScopeTest`: subjects that are not patients, and expressions about the whole population
- `r4/SplitInvarianceTest`: merged parts of a cohort give the same report as the whole
- `r4/R4MeasureReportBuilderTest`: that a `ScoredMeasure` is written as it is
- For whole measures with CQL see `measure-testing-framework.md`
