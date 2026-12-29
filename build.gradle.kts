plugins {
    alias(libs.plugins.sonarqube)
    alias(libs.plugins.kover)
    jacoco
    id("cqf.ci-conventions")
    id("cqf.git-version")
    id("cqf.spotless-conventions")
}

// Required for the JaCoCo ant dependency used by the aggregate report task
repositories { mavenCentral() }

sonar {
    properties {
        property("sonar.organization", "cqframework")
        property("sonar.projectKey", "cqframework_clinical-reasoning")
        property("sonar.host.url", "https://sonarcloud.io")
        property("sonar.java.source", "17")
        property("sonar.java.target", "17")
        property(
            "sonar.coverage.jacoco.xmlReportPaths",
            listOf(
                    "${layout.buildDirectory.get()}/reports/jacoco/jacocoAggregateReport/jacocoAggregateReport.xml",
                    "${layout.buildDirectory.get()}/reports/kover/report.xml",
                )
                .joinToString(","),
        )
        property("sonar.java.coveragePlugin", "jacoco")
        property("sonar.exclusions", "**/generated/**,**/benchmark/**")
        property("sonar.coverage.exclusions", "**/config/**,**/constants/**")
    }
}

// Ensure the sonar task generates the aggregate JaCoCo report first so coverage data is available
tasks.named("sonar") {
    dependsOn("jacocoAggregateReport")
    dependsOn("koverXmlReport")
}

// Aggregate JaCoCo reports from all subprojects that apply the jacoco plugin
tasks.register<JacocoReport>("jacocoAggregateReport") {
    group = "verification"
    description = "Generates an aggregate JaCoCo report across all subprojects."

    val jacocoSubprojects = subprojects.filter { it.plugins.hasPlugin("jacoco") }
    dependsOn(jacocoSubprojects.map { it.tasks.named("test") })
    // The tests of those subprojects also run the code of Kotlin modules, which Kover does not see
    val koverSubprojects =
        subprojects.filter { it.plugins.hasPlugin("org.jetbrains.kotlinx.kover") }
    dependsOn(koverSubprojects.map { it.tasks.named("jvmMainClasses") })

    sourceDirectories.setFrom(
        jacocoSubprojects.map { it.the<SourceSetContainer>()["main"].allSource.srcDirs },
        koverSubprojects.flatMap { project ->
            listOf("commonMain", "jvmMain").map { project.file("src/$it/kotlin") }
        },
    )
    classDirectories.setFrom(
        jacocoSubprojects.map { it.the<SourceSetContainer>()["main"].output },
        koverSubprojects.map { it.layout.buildDirectory.dir("classes/kotlin/jvm/main") },
    )
    executionData.setFrom(
        jacocoSubprojects.map {
            it.tasks.named<Test>("test").map { task ->
                task.extensions.getByType<JacocoTaskExtension>().destinationFile!!
            }
        }
    )

    reports {
        xml.required = true
        html.required = true
    }
}

// Aggregate Kover reports from all subprojects that apply the Kover plugin
subprojects {
    plugins.withId("org.jetbrains.kotlinx.kover") {
        rootProject.dependencies.add("kover", rootProject.project(path))
    }
}
