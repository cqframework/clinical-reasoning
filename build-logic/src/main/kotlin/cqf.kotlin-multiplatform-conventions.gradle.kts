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
