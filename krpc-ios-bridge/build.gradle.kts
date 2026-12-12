import java.util.Properties

plugins {
    `java-gradle-plugin`
    `kotlin-dsl`
    `maven-publish`
    id("com.gradle.plugin-publish") version "2.0.0"
}

// Build incluido (includeBuild) sin settings propio: la versión única (krpcVersion) se lee a mano.
val repoProperties = Properties().apply {
    projectDir.resolve("../gradle.properties").inputStream().use { load(it) }
}

group = "es.fames.kotlin"
version = repoProperties.getProperty("krpcVersion")

gradlePlugin {
    website.set("https://github.com/ElFames/krpc-library")
    vcsUrl.set("https://github.com/ElFames/krpc-library")

    plugins {
        create("krpcIosBridge") {
            id = "es.fames.krpc.ios.bridge"
            implementationClass = "es.fames.krpc.ios.bridge.KrpcIosBridgePlugin"

            displayName = "Krpc iOS Bridge"
            description = "Generate the Swift gRPC transport that krpc-client uses on iOS"
            tags.set(listOf("rpc", "grpc", "kotlin", "kmp", "ios", "swift"))
        }
    }
}

publishing {
    publications.withType<MavenPublication>().configureEach {
        if (name == "pluginMaven") {
            artifactId = "krpc-ios-bridge"
        }
        pom {
            name.set("Krpc-iOS-Bridge")
            description.set("Generate the Swift gRPC transport that krpc-client uses on iOS")
            url.set("https://github.com/ElFames/krpc-library")
        }
    }
}

repositories {
    mavenCentral()
}

dependencies {
    compileOnly("org.jetbrains.kotlin:kotlin-gradle-plugin")

    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(21)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
