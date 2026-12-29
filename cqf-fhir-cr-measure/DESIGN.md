# Design of the measure evaluation core

This document is for developers who change or review how measures are evaluated, or who use this module in another application. It explains how the module works and why, so that you can tell what a change affects.

- To follow a request from HTTP to the report, or to find the class for a change, read the [developer guide](../docs/src/doc/docs/developer-guide.md#measure-evaluation-from-request-to-report).
- To run the tests: `./gradlew :cqf-fhir-cr-measure:allTests`.

## Overview

A measure asks a question about a group of people, such as "how many of our patients with diabetes had their eyes examined?". The question is written in CQL. `cqf-fhir-cr-measure` evaluates that CQL for each person, decides who counts, and calculates the score.

The module exists so that these rules are in one place. They are the same for every FHIR version, for one subject or a million, and for one process or many. It is common Kotlin and does not depend on HAPI FHIR.

```mermaid
flowchart TB
    def["MeasureDef<br/>what the measure says"] -- check --> checked["CheckedMeasure"]
    checked -- "evaluate CQL" --> results
    subgraph one["One subject at a time"]
        results["SubjectCql<br/>CQL values"] -- "membership,<br/>functions" --> rows["MeasureRows<br/>keys, flags and numbers"]
    end
    rows -- "add up" --> totals["MeasureTotals"]
    totals -- score --> scored["ScoredMeasure<br/>what the report says"]
```

Boxes are data, and arrows are steps. Three ideas explain most of the design:

1. **One subject at a time.** CQL values are only kept until the next subject.
2. **Rows and totals are plain data.** They can be stored, sent to another process and merged.
3. **Check first.** A measure that cannot work gets one error, before any subject is evaluated.

### Terms

| Term | Meaning |
|---|---|
| Subject | Whom or what a measure is evaluated for, such as `Patient/123`. It can be a resource of any type |
| Cohort | The subjects that one report is about |
| Population | A part of the cohort that the measure names, such as the denominator |
| Group | A set of populations in a measure, with its own score. A measure has one or more |
| Scoring | How a group is scored, such as proportion or ratio. It decides which populations a group must have |
| Criteria | The CQL expression that says who or what is in a population |
| Basis | What a population consists of. If it is `boolean`, a population consists of subjects. If it is a type, such as `Encounter`, it consists of resources of that type |
| Item | One thing that a population consists of: a subject or, for example, an encounter |
| Membership | Which populations an item counts in. That can be fewer than those whose criteria it meets |
| Observation | A number that a CQL function returns for an item, such as the length of a stay |
| Aggregate method | How a group's observations become one number, such as `sum` or `median` |
| Stratifier, stratum | A stratifier divides populations into parts, such as by age group. Each part is a stratum |
| Criteria stratifier | A stratifier whose CQL returns items. It has one stratum, which consists of those items |
| Function stratifier | A stratifier that calls a CQL function for each item, and so gives each item a value |
| Supporting evidence | Results of expressions that an individual report shows, to explain why the subject counts |
| Supplemental data | Other CQL results that a report shows, such as sex. They do not affect the counts |
| Individual report | A report about one subject |
| Rows | What is kept of one subject |
| Session | A `MeasureSession`: the measures of a request, ready to be evaluated on one CQL engine |
| Totals | What the rows of any number of subjects add up to |

A reference such as `MeasurePipeline.kt:61` is a file and a line. Line numbers are those of the commit that last changed this document.

## Boundaries

```mermaid
flowchart LR
    subgraph edge["cqf-fhir-cr, with HAPI FHIR"]
        direction TB
        service["MeasureService, MeasureRun"]
        version["MeasureVersion<br/>R4 and DSTU3"]
        hapi["BaseHapiFhirModel"]
    end
    subgraph core["cqf-fhir-cr-measure"]
        direction TB
        pipeline["MeasurePipeline"]
        session["MeasureSession"]
        model["FhirModel (interface)"]
    end
    engine["CQL engine"]

    service --> version
    version --> hapi
    service --> pipeline
    service --> session
    pipeline --> session
    pipeline --> model
    hapi -. implements .-> model
    session --> engine
```

| Inside | Outside, in `cqf-fhir-cr` |
|---|---|
| Definitions of measures, without a FHIR version | Reading a `Measure` into a definition |
| Checks of a measure against its compiled library | Finding measures, libraries and subjects |
| Evaluating CQL on an engine that it is given | Making the engine, with data and terminology |
| Membership, observations, strata, supplemental data | Finding the measurement period of each library |
| Totals and scores | Writing a `MeasureReport` |

The package `common` has the definitions, the checks and the CQL side. The package `pipeline` has everything from the CQL results to the scores.

## The pipeline

`MeasurePipeline.evaluate` is the whole evaluation (`MeasurePipeline.kt:63`):

```kotlin
fun evaluate(subjects: Iterable<String>, consumer: ScoreConsumer) {
    val measures = source.check()
    if (evalType.isIndividual) {
        for (subject in subjects) {
            val scores = measures.totalsFor(listOf(subject)).scored()
            consumer.accept(subject, scores)
        }
    } else {
        val scores = measures.totalsFor(subjects).scored()
        consumer.accept(null, scores)
    }
}
```

For an individual report, the cohort is one subject. Otherwise it is all subjects. The steps are the same for both. `consumer` receives the scores, with the subject that they are about, or null if they are about all. Individual reports also get details, such as the resources that CQL used (`MeasurePipeline.kt:122`).

`evaluateSubject` evaluates the CQL of all measures for one subject. `evaluateMeasure` then takes one of the measures through three steps (`MeasurePipeline.kt:100`):

1. Decide which items count in which populations.
2. Call the measure's functions for the items that count.
3. Make rows of the result.

### Data lifecycle

| Data | What it is | Lives |
|---|---|---|
| `EvaluationPlan` | Definitions, names of libraries, the period, the parameters and the kind of report. Nothing in it is compiled | For the request. It can be sent to other processes |
| `MeasureDef` and its parts | What the measure says. It never changes, and has no results | As long as the plan |
| `CheckedMeasure` | A definition, and what is wrong with it if anything is | For the evaluation |
| `SubjectCql` | What CQL returned for one subject, and a way to call functions | Until the next subject |
| `MeasureRows` | One subject's rows for one measure: keys, flags and numbers | Until it is added to the totals, unless the caller stores it |
| `MeasureTotals` | Totals of any number of subjects | Until the score |
| `ScoredMeasure` | Everything that a report says, in the order of the definition | Until the report is written |

**CQL values stop at the rows.** They can refer to whole FHIR resources. If they were kept for a cohort, memory would grow with its data.

**Totals are small.** Their size depends on the number of strata and of distinct supplemental data values, and not on the number of subjects. There are four exceptions, which keep something of each subject (`MeasureTotals.kt:26`):

- reports that list their subjects
- medians
- criteria stratifiers, if the basis is not `boolean`
- errors that concern one subject

## Evaluation sequence

```mermaid
sequenceDiagram
    participant P as MeasurePipeline
    participant S as MeasureSession
    participant E as CQL engine
    participant A as MeasureTotals

    P->>S: check()
    S-->>P: checked measures
    loop each subject
        P->>S: evaluate(subject, measures)
        S->>E: enter the subject's context
        S->>E: evaluate the libraries of all measures
        E-->>S: results
        S-->>P: SubjectCql
        P->>P: decide membership
        P->>S: call functions for the items that count
        S->>E: evaluate a function
        E-->>S: value
        S-->>P: value
        P->>P: make rows
        S->>E: leave the context
        P->>A: add the rows
    end
    P->>P: score the totals
```

Two things in this order matter:

- **All measures are evaluated for a subject before the next subject.** The engine drops its cached expression results when the subject changes. Measures often share libraries, so they share those results (`MeasureSession.kt:115`).
- **Functions are called while the engine is still in the subject's context.** Their bodies can retrieve the subject's data. This is why `SubjectCqlSource.evaluate` takes a function that uses the results, and does not return them (`SubjectCqlSource.kt:19`).

A batch is a set of libraries that the engine evaluates together, with the same parameters. The libraries of all measures are normally one batch. There is one exception: two measures include the same library, and need different periods in it. Those two are evaluated in separate batches, one after the other (`LibraryPeriods.java:28`, in `cqf-fhir-cr`).

## Validation

`MeasureChecks` finds what would fail in the same way for every subject:

| What is wrong | Where it is checked |
|---|---|
| The library does not compile, or one of its value sets cannot be expanded | `MeasureChecks.kt:39` |
| A population that the scoring requires is missing, or one is there that it does not allow | `ScoringPopulations.kt:63` |
| An expression is missing from the measure or the library | `MeasureChecks.kt:207`, `MeasureChecks.kt:177` |
| An expression is a function where the measure needs a value, or the reverse | `MeasureChecks.kt:126` |
| An observation has no aggregate method, or CQL declares a type other than `Integer` or `String`. A type that is still open is checked per subject | `MeasureChecks.kt:96`, `MeasureChecks.kt:170` |
| The type that CQL declares cannot fit the basis or the stratifier | `MeasureChecks.kt:227` |

The measure then gets one error and is not evaluated. Without these checks, the error would be repeated for each subject. It would be hidden if no subject needed the wrong part.

**Declared types do not decide everything.** A choice of types, or a type that others derive from, can turn out right or wrong. `ResultTypes` rejects a declared type only if it can never be right (`ResultTypes.kt:87`). It checks the results of each subject for the rest (`ResultTypes.kt:124`).

**A session remembers its checks, but not the failure of a library.** That failure can pass, such as when a terminology server is not reachable for a while (`MeasureSession.kt:82`).

**A library that cannot be found is the exception.** It is reported when it is evaluated, and so for each subject, because callers rely on that type of exception (`MeasureChecks.kt:36`).

## Membership

CQL evaluates the criteria of each population on their own. An item that meets the criteria does not always count. `SubjectMembership` decides where each item counts (`SubjectMembership.kt:121`):

| An item that meets the criteria of | counts there only if it also counts in | and does not count in |
|---|---|---|
| Denominator | Initial population | |
| Denominator exclusion | Denominator | |
| Numerator | Denominator | Denominator exclusion |
| Numerator exclusion | Numerator | |
| Denominator exception | Denominator | Numerator |
| Measure population | Initial population | |
| Measure population exclusion | Measure population | |

- **Only one subject's results are read.** The cost does not depend on the size of the cohort.
- **Resources are the same item if their type and id are the same.** Other CQL values are compared with CQL's `=` (`CqlEquality.kt:42`).
- **There is no option to turn it off.** Without these rules, the counts are not those of the measure.

To see what CQL returned, before membership, there are two ways:

- **In code**, observe a run: `run.observedBy(cql -> ...)` (`MeasureRun.java:59`). The observer gets the `SubjectCql` of each subject. It has the results of each measure by the name of the expression, such as `Numerator`.
- **In an individual report**, declare the expression as supporting evidence in the measure. This also works for a request over HTTP.

## Stratification

A stratifier divides the items that count. It does not change where they count.

- **A criteria stratifier has one stratum**, with the items that its criteria returned (`Stratification.kt:58`).
- **Any other stratifier has a stratum for each combination of its components' values** (`ValueStrata.kt:59`). A function gives each item a value, and so divides the items. A single value, such as the subject's gender, holds for all of them. An item with several values is in several strata.

`ValueStrata` finds the strata of one subject. `Stratification` counts the subject's items in them, for each population.

## Scoring

`MeasureScorer` makes a score from the totals of a group (`MeasureScorer.kt:43`). The letters stand for counts: n is the numerator, d the denominator, nx and dx their exclusions, and dex the denominator exception.

| Scoring | Score |
|---|---|
| Proportion, ratio | (n - nx) / (d - dx - dex) |
| Ratio with observations | The numerator's observations / the denominator's observations, each combined by its aggregate method |
| Continuous variable | The observations, combined by their aggregate method |
| Cohort | None |

A measure can say that a decrease is an improvement. Then the score of a proportion, or of a ratio with observations, is 1 minus the value above (`MeasureScorer.kt:156`). A ratio of counts does not change.

A stratum of a proportion or a ratio of counts is scored as n / d. The other two are scored as for the group, but never as 1 minus the value.

## Error handling

An error should cost as little as possible, and never leave a count that looks right and is not. Two things fall short of that: DSTU3 reports, see below, and some of the [known limitations](#known-limitations).

| What fails | What is lost | Stage recorded in the error | Where |
|---|---|---|---|
| The measure or its library | The measure, for everybody. Other measures are not affected | `BIND` | `MeasureChecks.kt:91` |
| The CQL of one library, for a subject | The subject, in the measures of that library | `CQL` | `MeasureSession.kt:170` |
| The whole CQL evaluation of a subject | The subject, in all measures of the batch | `CQL` | `MeasureSession.kt:158` |
| An observation or stratifier function | The subject, in that measure | `CQL` | `MeasurePipeline.kt:149` |
| The results of a population, such as a wrong type | The subject, in that group of populations | `MEMBERSHIP` | `MeasurePipeline.kt:130` |
| A value of a stratifier, such as a wrong type | The subject, in that stratifier | `STRATIFICATION` | `GroupRows.kt:39` |
| A supplemental data element | That element, for the subject | `SUPPLEMENTAL_DATA` | `SupplementalData.kt:35` |
| Supporting evidence of an individual report | That evidence. The subject still counts | `EVIDENCE` | `IndividualEvidence.kt:44` |

- **One failed expression costs the whole library.** The engine returns either results or an exception for a library, and not both (`CqlEngine.evaluate`, version 5.10.0).
- **Errors travel with the data.** They are in the rows of a subject, in the totals and in the scored measure.
- **An R4 report shows them.** Each error is a contained `OperationOutcome` (`R4MeasureReportBuilderContext.java:181`), and the status of the report is `error` (`R4MeasureReportBuilder.java:89`). The text names the subject if the error concerns only one (`EvaluationError.kt:31`). The counts of the other subjects are still there.
- **A DSTU3 report does not show them.** `Dstu3MeasureReportBuilder` does not write errors, so they are only in the `ScoredMeasure` and the log.
- **An invalid request throws.** An example is a subject without a type (`MeasureSession.kt:200`). `cqf-fhir-cr` turns the exception into a bad request (`MeasureRequests.java:17`).

## Parallel evaluation

Rows and totals are serializable, so a cohort can be divided between threads or processes. Each one evaluates a part. The totals are merged, and only the merged totals are scored.

```mermaid
flowchart LR
    plan["EvaluationPlan"] --> a["Session A<br/>subjects 1 to 1,000"]
    plan --> b["Session B<br/>subjects 1,001 to 2,000"]
    plan --> c["Session C<br/>subjects 2,001 to 3,000"]
    a -- totals --> merge["merge"]
    b -- totals --> merge
    c -- totals --> merge
    merge -- score --> scored["ScoredMeasure"]
```

Each part returns its totals. One process then merges and scores them. For one measure:

```kotlin
val whole = parts.reduce { a, b -> a.merge(b) }   // each part is a MeasureTotals
val scored = MeasureScorer.score(whole)
```

`MeasureRun` in `cqf-fhir-cr` has the same for reports: `totals` for a part, and `reportsOf` for the merged totals.

- **Make the plan once.** It has the time of the evaluation, so `Now()` is the same everywhere (`EvaluationPlan.kt:11`).
- **Give each thread or process its own engine and session.** Neither is thread-safe (`MeasureSession.kt:22`). A session made with `on()` shares state with the one it was made from, so keep both on one thread (`MeasureSession.kt:78`).
- **Merge the parts in any order.** Sums are exact decimals, so the order does not change them (`ObservationTotals.kt:14`). `SplitInvarianceTest` compares divided cohorts with whole ones.
- **Merge each part once.** The totals do not know which subjects they are made of, so a part that is merged twice counts twice.
- **Do not make a score from scores.** Neither those of subjects nor those of parts add up to the score of the whole.
- **If one part could not use a measure, nobody counts in it.** Otherwise the counts of the other parts would look complete. So if one process cannot reach the terminology server, evaluate its part again before merging (`MeasureScorer.kt:48`).

There are two ways to divide the work, and both give the same report:

| Method | Returns | Use it to |
|---|---|---|
| `totals` (`MeasurePipeline.kt:164`) | Totals for each measure | Make a report. Little data is sent |
| `rows` (`MeasurePipeline.kt:172`) | Rows for each subject | Store each subject's part, or add it up elsewhere |

**Rows and totals have no version.** They use Java serialization without a fixed `serialVersionUID`. Expect to read them only with the version of the module that wrote them (an inference, not tested). To keep rows for longer, store them in a format of your own.

## FHIR version independence

CQL returns FHIR values as its own `ClassInstance`, and the core reads those directly. Little is left that takes a FHIR library or depends on the version. It is behind two interfaces:

- **`FhirModel`** is what the core asks (`FhirModel.kt:6`). Is this value or type a resource? How is a resource written as JSON? How is supporting evidence encoded? Do measures of this version state a basis? `BaseHapiFhirModel` answers with HAPI FHIR.
- **`MeasureVersion`** is what `cqf-fhir-cr` asks (`MeasureVersion.java:24`). It reads measures and parameters, and writes reports. The core does not know it.

**The module compiles to JavaScript so that the boundary holds** (`build.gradle.kts:9`). With the JVM as the only target, the Kotlin compiler would accept JVM classes in common code. Only a review could keep them out. Code that needs such a class belongs in `cqf-fhir-cr`, behind an interface such as `FhirModel`. The tests also run on Node.js.

## Design decisions

| Decision | Reason | Cost |
|---|---|---|
| Definitions never change and hold no results | Results on a definition tie all subjects together in memory, and then the definition cannot be shared | Results refer to parts of the definition by their position |
| Rows between CQL and totals | Memory does not grow with CQL results, and rows can be stored or sent | A report can only show what rows have. New content needs a new field |
| Individual and population reports take the same way | One set of rules, so the two cannot disagree | Individual details are a separate part of the result, for these reports only |
| Check first, evaluate later | One clear error, and no work for a measure that cannot succeed | A measure is rejected for a wrong part even if no subject needs it |
| Membership after CQL, per subject | Its cost does not depend on the cohort | None known |
| Read CQL values, not HAPI objects | No conversion, and no FHIR library | The tests write CQL values by hand. `FhirValuesContractTest` checks that they are like the real ones |
| A module of its own | The dependency on HAPI FHIR cannot come back unnoticed | Class and package names are kept from `cqf-fhir-cr`, so this module and an older `cqf-fhir-cr` cannot be on one classpath |

`ArchitectureTest` in `cqf-fhir-cr` fails the build if a change breaks some of these decisions. For example, it rejects a field for results on a definition, a FHIR library in the core, or membership that is decided in another place.

## Known limitations

- **No measure has been evaluated on JavaScript.** The core compiles and its tests pass there, but nothing provides FHIR data to the engine.
- **Expressions in the context `Unfiltered` need everybody's data.** When a cohort is divided, each process needs an engine that has all of it.
- **The score of a stratum does not subtract exclusions or exceptions, and ignores that a decrease is an improvement**, although the score of the group follows both (`MeasureScorer.kt:116`).
- **An item in both the denominator exclusion and the denominator exception is subtracted twice** from the denominator of the score. Membership does not relate these two (`SubjectMembership.kt:135`, [#1203](https://github.com/cqframework/clinical-reasoning/issues/1203)).
- **A stratum counts an item twice** if a function stratifier returns the same value twice for it ([#1183](https://github.com/cqframework/clinical-reasoning/issues/1183)).
- **Observations must be integers, or strings with a number.** A decimal or a Quantity is an error (`GroupFunctions.kt:116`).
- **DSTU3 results are not checked against a basis**, because DSTU3 measures do not state one (`Dstu3MeasureVersion.java:49`).
