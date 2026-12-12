package es.fames.krpc.ios.bridge

import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.tasks.AbstractKotlinCompile
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeCompile

/**
 * es.fames.krpc.ios.bridge: generates the Swift side of krpc-client's iOS transport
 * (`IosGrpcTransport.swift`, built on grpc-swift) inside the app's Xcode project. Only needed by apps that
 * run krpc-client on iOS; code generation from .proto files lives in es.fames.krpc.proto.kodegen.
 */
class KrpcIosBridgePlugin : Plugin<Project> {

    override fun apply(project: Project) {
        val extension = project.extensions.create<KrpcIosBridgeExtension>("krpcIosBridge")

        val generateIosGrpcTransportTask = project.tasks.register<GenerateIosGrpcTransportTask>("generateIosGrpcTransport") {
            moduleDirPath.set(project.projectDir.absolutePath)
            searchRootDirPath.set(extension.iosAppSearchDir.orElse(project.provider { project.rootDir.absolutePath }))
        }

        project.plugins.withId("org.jetbrains.kotlin.multiplatform") {
            project.tasks.withType<AbstractKotlinCompile<*>>().configureEach {
                dependsOn(generateIosGrpcTransportTask)
            }
            project.tasks.withType<KotlinNativeCompile>().configureEach {
                dependsOn(generateIosGrpcTransportTask)
            }
        }
    }
}
