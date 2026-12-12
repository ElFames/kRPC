import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Tests de integración del código que genera krpc-proto-kodegen: se generan clases a partir de los
// .proto de protos/ y se prueban sobre krpc-core en todas las plataformas (commonTest) y contra
// protobuf-java, la implementación de referencia de Google (jvmTest). No se publica.
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    // kodegen engancha la tarea generateDebugProto, que solo existe con el plugin Android clásico.
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.krpcProtoKodegen)
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }
    jvm()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            // El .proto de servicio genera clientes sobre krpc-client (que trae krpc-core).
            implementation(project(":krpc-client"))
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        jvmTest.dependencies {
            implementation(libs.protobuf.java)
            // Servidor gRPC real para probar los servicios generados de extremo a extremo.
            implementation(libs.grpc.netty.shaded)
            implementation(libs.grpc.stub)
        }
    }
}

android {
    namespace = "es.fames.krpc.tests"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kodegen {
    protoDirs.from("protos")
}

// Los tests JVM cargan el descriptor que produce protoc para construir los mismos mensajes con protobuf-java.
tasks.named<Test>("jvmTest") {
    val descriptorSet = layout.buildDirectory.file("krpc-kodegen/descriptor.pb")
    inputs.file(descriptorSet)
    systemProperty("krpc.descriptorSet", descriptorSet.get().asFile.absolutePath)
}
