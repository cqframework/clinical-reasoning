# Measure Evaluation Pipeline and Scoring

## Overview

Measure evaluation is one line, the first method of `MeasurePipeline`. Nothing is written back to an earlier step.

```
check measures ─> subjects × measures ─> rows ─> totals ─> score
```

`MeasureService` prepares a `MeasureRun`, which takes subjects through the pipeline and has the report builder of the FHIR version write each `ScoredMeasure`.

- Measures are checked before any subject, from the types that CQL declares. A wrong measure gets one error and is not evaluated.
- A batch of subjects is the only input. One subject is a batch of one, and a single report is `MeasureRun.first`.
- Subjects are evaluated one at a time, all measures for each. Functions are called after membership, for the items that count. Only rows are kept.
- A subject is a reference to a resource of any type, not only a patient.
- An individual report takes the same steps, for a cohort of one.
- Only the two ends know a FHIR version. `measure/common` and `measure/pipeline` do not.
- `ArchitectureTest` fails the build when these rules are broken.

## Where does a change belong?

| Change | Stage |
|---|---|
| Something new in the Measure resource | Def builders, and a field of the (immutable) definition |
| What makes a measure invalid | `MeasureChecks`, and `ResultTypes` for types |
| Which populations an item counts in | `SubjectMembership` |
| Which observations count | `SubjectMembership.itemsToObserve` |
| What a function is called for | `GroupFunctions`. What it returned is in `FunctionResults` |
| Which stratum an item is in | `Stratification` |
| Evidence of individual reports | `IndividualEvidence` |
| How values are compared or shown | `FhirValues` |
| Anything about more than one subject | `MeasureTotals`, including `merge` |
| Scores | `MeasureScorer`, with the arithmetic in `MeasureScoreCalculator` |
| How a report shows something | Report builder of each FHIR version |

Do not:
- add results or setters to `MeasureDef`, `GroupDef`, `PopulationDef`, `StratifierDef` or `SdeDef`
- keep CQL values or FHIR resources in rows or totals
- count, compare or score in a report builder
- add an option that turns membership or scoring off. To see what CQL returned, observe it with `MeasureRun.observedBy`, or report supporting evidence (`SupportingEvidenceMode`).

## Types (`cqf-fhir-cr/.../measure/pipeline/`)

| Type | Role |
|---|---|
| `MeasurePipeline` | The steps, in order. Start here |
| `EvaluationPlan` (`common`) | The measures to evaluate and the kind of report. Made once for a run |
| `SubjectCqlSource` (`common`) | Checks the measures, and gives the CQL results of one subject at a time (`SubjectCql`). `MeasureSession` does so with an engine |
| `SubjectMeasure` | The subject and measure being evaluated. `attempt` runs a part and records its error |
| `SubjectMembership`, `GroupFunctions` | Which items count, and what functions return for those |
| `SubjectGroup` | Both of these for one group. All rows are made from it |
| `GroupRows`, `Stratification`, `SupplementalData`, `IndividualEvidence` | One subject's CQL results to rows and details |
| `SubjectRows`, `MeasureRows` | One subject's rows |
| `IndividualDetails` | Evidence and evaluated resources, kept apart from the rows. Only for individual reports |
| `MeasureTotals`, `ObservationTotals` | Totals. `merge` combines parts of a cohort in any order |
| `MeasureScorer` | Totals to a `ScoredMeasure` |
| `ScoredMeasure` | Everything that a report says. Immutable |
| `ScoredReport` | A `ScoredMeasure` and its report |

## Scores

| `MeasureScoring` | Score | Stratum score |
|---|---|---|
| PROPORTION, RATIO | (n - nx) / (d - dx - dex) | n / d |
| RATIO with observations | numerator aggregate / denominator aggregate | The same, for the stratum's observations |
| CONTINUOUSVARIABLE | Aggregate of the observations | The same, for the stratum's observations |
| COHORT | None | None |

A cohort's score comes from its totals, never from the scores of subjects or parts. For proportions and ratios with observations, the group score is adapted to a "decrease" improvement notation.

## Extensions on group and stratum populations

| Constant in `MeasureConstants` | Purpose |
|---|---|
| `EXT_CQFM_AGGREGATE_METHOD_URL` | Aggregate method (sum, avg, min, max, median, count) |
| `EXT_AGGREGATION_METHOD_RESULT` | `ScoredMeasure.Population.observationTotal` |
| `EXT_CQFM_CRITERIA_REFERENCE` | The population that a measure observation is about |

## Tests

- `pipeline/MeasurePipelineTest`, `pipeline/MeasureScorerTest`: use `TestMeasure` to say what CQL returned for some subjects, and check the `ScoredMeasure`
- `pipeline/FhirValuesTest`: keys and text of values for each FHIR version
- `r4/MeasureChecksTest`: which declared types are accepted, for FHIR and QICore
- `r4/SubjectScopeTest`: subjects that are not patients, and expressions about the whole population
- `r4/SplitInvarianceTest`: merged parts of a cohort give the same report as the whole
- `r4/R4MeasureReportBuilderTest`: that a `ScoredMeasure` is written as it is
- For whole measures with CQL see `measure-testing-framework.md`
