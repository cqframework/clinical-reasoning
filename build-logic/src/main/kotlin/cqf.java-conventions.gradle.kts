plugins {
    `java-library`
    id("cqf.jvm-common-conventions")
}

java { toolchain { languageVersion = JavaLanguageVersion.of(17) } }

tasks.named("checkstyleTest") { enabled = false }

tasks.named<Test>("test") { exclude("**/*IT.class") }

tasks.register<Test>("integrationTest") {
    description = "Runs integration tests."
    group = "verification"

    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath

    useJUnitPlatform()
    include("**/*IT.class")
    shouldRunAfter(tasks.named("test"))
}
