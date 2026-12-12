import java.util.Properties

plugins {
    `java-gradle-plugin`
    `kotlin-dsl`
    `maven-publish`
    id("com.gradle.plugin-publish") version "2.0.0"
}

// Build incluido (includeBuild) sin settings propio: no hereda el gradle.properties del repo, así que
// la versión única (krpcVersion) se lee de él a mano.
val repoProperties = Properties().apply {
    projectDir.resolve("../gradle.properties").inputStream().use { load(it) }
}

group = "es.fames.kotlin"
version = repoProperties.getProperty("krpcVersion")

gradlePlugin {
    website.set("https://github.com/ElFames/krpc-library")
    vcsUrl.set("https://github.com/ElFames/krpc-library")

    plugins {
        create("kodegen") {
            id = "es.fames.krpc.proto.kodegen"
            implementationClass = "es.fames.krpc.kodegen.KodegenPlugin"

            displayName = "Krpc Proto Kodegen"
            description = "Generate Kotlin Multiplatform protobuf messages (and optionally gRPC clients) from .proto files"
            tags.set(listOf("rpc", "protobuf", "kotlin", "kmp", "codegen"))
        }
    }
}

publishing {
    publications.withType<MavenPublication>().configureEach {
        // Solo la publicación de la implementación cambia de artifactId; el marcador del plugin debe
        // conservar sus coordenadas <pluginId>.gradle.plugin para que plugins { id(...) } lo resuelva.
        if (name == "pluginMaven") {
            artifactId = "krpc-proto-kodegen"
        }
        pom {
            name.set("Krpc-Proto-Kodegen")
            description.set("Generate Kotlin Multiplatform protobuf messages (and optionally gRPC clients) from .proto files")
            url.set("https://github.com/ElFames/krpc-library")
        }
    }
}

repositories {
    mavenCentral()
}

dependencies {
    compileOnly("org.jetbrains.kotlin:kotlin-gradle-plugin")
    implementation("com.google.protobuf:protobuf-gradle-plugin:0.9.6")
    implementation("com.squareup:kotlinpoet:2.2.0")
    implementation("com.google.protobuf:protobuf-java-util:4.33.5")

    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(21)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
