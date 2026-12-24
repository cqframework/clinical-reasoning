plugins {
    id("cqf.kotlin-multiplatform-conventions")
    id("cqf.animal-sniffer-conventions")
    id("cqf.publishing-conventions")
}

kotlin {
    // Without a second target, the compiler would accept JVM classes in commonMain
    js { nodejs() }

    sourceSets {
        commonMain {
            dependencies {
                // Not cqf-fhir-utility or cqf-fhir-cql, which would bring HAPI FHIR
                api(libs.cql.engine)
                implementation(libs.kotlin.logging)
            }
        }
    }
}
