@file:Suppress("DEPRECATION")

import org.jetbrains.dokka.gradle.DokkaTask

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.androidLint)
    alias(libs.plugins.dokka)
    `maven-publish`
    signing
}

group = "es.fames.kotlin"
version = providers.gradleProperty("krpcVersion").get()

val dokkaOutputDir = "$buildDir/dokka"

tasks.getByName<DokkaTask>("dokkaHtml") {
    outputDirectory.set(file(dokkaOutputDir))
}

val deleteDokkaOutputDir by tasks.register<Delete>("deleteDokkaOutputDirectory") {
    delete(dokkaOutputDir)
}

val javadocJar = tasks.register<Jar>("javadocJar") {
    dependsOn(deleteDokkaOutputDir, tasks.dokkaHtml)
    archiveClassifier.set("javadoc")
    from(dokkaOutputDir)
}

publishing {
    publications.withType<MavenPublication>().configureEach {
        pom {
            name.set("Krpc-Client")
            description.set("A Kotlin Multiplatform gRPC runtime client")
            url.set("https://github.com/ElFames/krpc-library")
        }
    }
}

kotlin {

    jvm()

    androidLibrary {
        namespace = "es.fames.krpc.client"
        compileSdk = 36
        minSdk = 24
    }

    withSourcesJar()

    val xcfName = "krpc-client"

    iosX64 {
        binaries.framework {
            baseName = xcfName
        }
    }

    iosArm64 {
        binaries.framework {
            baseName = xcfName
        }
    }

    iosSimulatorArm64 {
        binaries.framework {
            baseName = xcfName
        }
    }

    sourceSets {
        commonMain {
            dependencies {
                // Runtime de serialización del código generado: se expone porque las clases generadas
                // (y las firmas públicas del cliente) usan sus tipos.
                api(project(":krpc-core"))
                implementation(libs.kotlin.stdlib)
                // api: Flow forma parte de la API pública (GrpcClient y los servicios generados).
                api(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.io.core)
            }
        }

        commonTest {
            dependencies {
                implementation(libs.kotlin.test)
            }
        }

        androidMain {
            dependencies {
                implementation(libs.grpc.okhttp)
                implementation(libs.grpc.android)
                implementation(libs.grpc.stub)
            }
        }

        iosMain {
            dependencies {
            }
        }

        jvmMain {
            dependencies {
                implementation(libs.kotlinx.coroutinesSwing)
                implementation(libs.grpc.okhttp)
                implementation(libs.grpc.stub)
            }
        }

        jvmTest {
            dependencies {
                // Servidor gRPC real (localhost, puerto efímero) para DesktopGrpcTransportTest y GrpcClientTest:
                // grpc-okhttp es solo cliente, hace falta un transporte de servidor para las pruebas.
                implementation(libs.grpc.netty.shaded)
            }
        }
    }

}
