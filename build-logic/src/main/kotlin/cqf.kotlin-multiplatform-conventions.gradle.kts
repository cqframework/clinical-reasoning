plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kover)
}

kover { reports { total { xml { onCheck = true } } } }

kotlin {
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
    jvmToolchain(17)
    jvm()

    sourceSets { commonTest { dependencies { implementation(kotlin("test")) } } }
}

// Create the `api`, `implementation`, ... configurations for the cqf.jvm-common-conventions plugin
// to work.
mapOf(
        "api" to "jvmMainApi",
        "implementation" to "jvmMainImplementation",
        "compileOnly" to "jvmMainCompileOnly",
        "runtimeOnly" to "jvmMainRuntimeOnly",
        "testImplementation" to "jvmTestImplementation",
        "testCompileOnly" to "jvmTestCompileOnly",
        "testRuntimeOnly" to "jvmTestRuntimeOnly",
    )
    .forEach { (alias, target) ->
        val aliasConfiguration =
            configurations.create(alias) {
                isCanBeConsumed = false
                isCanBeResolved = false
            }
        configurations.named(target) { extendsFrom(aliasConfiguration) }
    }

apply(plugin = "cqf.jvm-common-conventions")

// Like cqf.java-conventions, don't run checkstyle on the test sources.
tasks.withType<Checkstyle>().configureEach {
    if (name.endsWith("Test")) {
        enabled = false
    }
}

// Gradle finds the JVM classes through the module metadata, which Maven doesn't read. For Maven,
// the
// main artifact depends on the one that has them.
plugins.withId("maven-publish") {
    configure<PublishingExtension> {
        publications
            .withType<MavenPublication>()
            .matching { it.name == "kotlinMultiplatform" }
            .configureEach {
                val jvmArtifact = "${project.name}-jvm"
                pom.withXml {
                    val root = asElement()
                    val document = root.ownerDocument
                    val dependencies =
                        root.getElementsByTagName("dependencies").item(0)
                            ?: root.appendChild(document.createElement("dependencies"))
                    val dependency = dependencies.appendChild(document.createElement("dependency"))
                    mapOf(
                            "groupId" to project.group.toString(),
                            "artifactId" to jvmArtifact,
                            "version" to project.version.toString(),
                            "scope" to "compile",
                        )
                        .forEach { (name, value) ->
                            dependency.appendChild(document.createElement(name)).textContent = value
                        }
                }
            }
    }
}
