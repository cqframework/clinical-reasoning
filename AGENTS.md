# AGENTS.md

## Project Overview

This is the CQF Clinical Reasoning on FHIR repository, which provides JVM-based, FHIR-enabled clinical reasoning components. The project implements FHIR Clinical Reasoning operations like Measure evaluation (`$evaluate-measure`), PlanDefinition application (`$apply`), and CQL evaluation capabilities.

See the [ARCHITECTURE.md](ARCHITECTURE.md) document for a detailed overview of the vision, architecture, design patterns, and coding standards used in this project.

## Build and Test Commands

### Building the Project
```bash
# Full build with tests
./gradlew build

# Build without tests
./gradlew assemble

# Compile only
./gradlew compileJava

# Parallel build (enabled by default via gradle.properties)
./gradlew build
```

### Running Tests
```bash
# Run all tests
./gradlew test

# Run tests in a specific module
./gradlew :cqf-fhir-cr:test

# Run a single test class
./gradlew :MODULE:test --tests ClassName

# Run a single test method
./gradlew :MODULE:test --tests "ClassName.methodName"

# Run integration tests
./gradlew integrationTest

# Skip tests
./gradlew assemble
```

### Kotlin Multiplatform Modules

Modules that apply `cqf.kotlin-multiplatform-conventions` use the standard Kotlin Multiplatform layout (`src/commonMain`, `src/jvmMain`, `src/jvmTest`).

### Code Formatting and Quality
```bash
# Check code formatting (runs in CI on PRs)
./gradlew spotlessCheck

# Apply code formatting fixes
./gradlew spotlessApply

# This project uses Palantir Java Format (configured in buildSrc convention plugins)
# Checkstyle runs automatically as part of the build
```

### Linked Builds (Cross-Repo Development)

To build against a local checkout of a dependency (e.g., CQL Engine) instead of Maven Central:

```bash
# Copy the template and set paths to your local checkouts
cp local.properties.example local.properties

# Edit local.properties — uncomment and set the path:
# cql.engine.path=../clinical_quality_language

# Build as normal — the settings plugin detects local.properties and includes the linked build
./gradlew build
```

Available linked builds are listed in `local.properties.example`. The registry is defined in `build-logic/src/main/kotlin/cqf/LinkedBuild.kt`.

In CI, the `resolveLinkedBuilds` task parses `Depends-On: org/repo#branch` directives from PR descriptions to automatically clone and link upstream repos.

### Running Benchmarks

JMH benchmarks in `cqf-fhir-benchmark` never run as part of `build`/`test`/`integrationTest`; they run only on request:

```bash
# Run all benchmarks (results: cqf-fhir-benchmark/build/reports/jmh/results.json)
./gradlew :cqf-fhir-benchmark:jmh

# Run a subset with custom JMH options (-PjmhArgs is passed to the JMH command line)
./gradlew :cqf-fhir-benchmark:jmh -PjmhArgs="Measures -f 2 -wi 3 -i 5"
```

See the Benchmarks section of `docs/src/doc/docs/developer-guide.md` for details.

### Other Useful Commands
```bash
# Generate Javadocs
./gradlew javadoc

# Build CLI fat JAR
./gradlew :cqf-fhir-cr-cli:bootJar

# Publish to local Maven repository
./gradlew publishToMavenLocal

# Build documentation locally (requires Python 3 and MkDocs)
cd docs/src/doc
pip3 install -r requirements.txt
mkdocs serve  # Browse at http://127.0.0.1:8000/
```

## Branch and PR Workflow

- **Main Branch**: `main` (target branch for PRs)
- **Feature Branches**: Create from `main` with descriptive names
- **PR Requirements**:
  - Must pass CI build
  - Must pass spotlessCheck formatting
  - Must pass checkstyle validation
  - Delete feature branches after merging
- **Commits**: Treated as snapshot builds, versions use -SNAPSHOT suffix

## Release and Publishing

- **Publishing**: Uses `maven-publish` plugin to Sonatype Central
- **Excluded Artifacts**: cqf-fhir-benchmark and docs are not published
- **Signing**: GPG signing required for releases (only when version is not SNAPSHOT)
- **BOM**: `cqf-fhir-bom` provides dependency management for all published modules

## Documentation

- Main documentation site: www.cqframework.org/clinical-reasoning
- Documentation source: docs/src/doc (MkDocs Material)
- API documentation: Generated via Javadoc task
- Key docs: operations.md, developer-guide.md, cql.md

### Docs for humans

- Name the reader and what they need to do before drafting.
- Start with what this is, why it exists, and one diagram. Use more diagrams later in the doc where they help.
- One document type per file: tutorial, how-to, reference, or explanation.
- Use Simple Technical English: short sentences, one idea each.
- Use names from the code. Define any other term on first use.
- Do not drop facts, limits, or caveats to be shorter.
- Cite file:line for claims about behavior. Mark inferences.
- Put agent-only implementation detail in a separate section or file.
- Before finishing, have a sub-agent with only this doc answer 5 likely reader questions. Fix what it gets wrong.

## Related Projects

- Clinical Quality Language: https://github.com/cqframework/clinical_quality_language
- HAPI FHIR: https://github.com/hapifhir/hapi-fhir
- CQL VS Code Extension: https://marketplace.visualstudio.com/items?itemName=cqframework.cql

## License

Apache License 2.0 - All contributions licensed under Apache 2.0
