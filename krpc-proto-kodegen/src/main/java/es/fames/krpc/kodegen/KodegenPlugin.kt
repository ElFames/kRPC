package es.fames.krpc.kodegen

import com.google.protobuf.gradle.GenerateProtoTask
import com.google.protobuf.gradle.ProtobufExtension
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.SourceDirectorySet
import org.gradle.api.plugins.ExtensionAware
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.tasks.AbstractKotlinCompile
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeCompile

private const val PROTOBUF_JAVA_VERSION = "4.28.2"

class KodegenPlugin : Plugin<Project> {

    override fun apply(project: Project) {
        project.pluginManager.apply("com.google.protobuf")
        project.dependencies.add("protobuf", "com.google.protobuf:protobuf-java:$PROTOBUF_JAVA_VERSION")


        val extension = project.extensions.create<KodegenExtension>("kodegen")
        // Set default value for generateImplementations
        extension.generateImplementations.convention(true)

        val outputDir = project.layout.buildDirectory.dir("generated/protos")
        val processedProtosDir = project.layout.buildDirectory.dir("generated/krpc-kodegen/processed-protos")
        val descriptorSetFile = project.layout.buildDirectory.file("krpc-kodegen/descriptor.pb").get().asFile

        // Register the preprocessing task — source directories come from the extension
        val processProtosTask = project.tasks.register<ProcessProtosTask>("processProtos") {
            inputDirectories.setFrom(extension.protoDirs)
            outputDirectory.set(processedProtosDir)
        }

        // 1. Configure the protoc artifact version.
        project.extensions.getByType<ProtobufExtension>().apply {
            protoc {
                artifact = "com.google.protobuf:protoc:4.28.2"
            }
            
            generateProtoTasks {
                all().forEach { task ->
                    task.dependsOn(processProtosTask)
                }
            }
        }

        // 2. Register our custom code generation tasks.
        val generateProtoKitTask = project.tasks.register("generateKotlinClasses", KotlinCodegenTask::class.java) {
            descriptorSet.set(descriptorSetFile)
            outputDirectory.set(outputDir)
            generateImplementations.set(extension.generateImplementations)
        }

        // 3. Hook generated code and configure sources.
        project.plugins.withId("org.jetbrains.kotlin.multiplatform") {
            project.extensions.getByType<KotlinMultiplatformExtension>()
                .sourceSets.findByName("commonMain")?.kotlin?.srcDir(outputDir)

            project.tasks.withType<AbstractKotlinCompile<*>>().configureEach {
                dependsOn(generateProtoKitTask)
            }

            project.tasks.withType<KotlinNativeCompile>().configureEach {
                dependsOn(generateProtoKitTask)
            }

            // Configure Android and shared proto source sets to point to the PROCESSED protos.
            // "com.android.base" is applied internally by application, library, and other
            // Android plugin flavors, so this covers KMP modules published as libraries too.
            project.plugins.withId("com.android.base") {
                val androidExtension = project.extensions.getByName("android")
                val sourceSets = androidExtension::class.java.getMethod("getSourceSets").invoke(androidExtension) as NamedDomainObjectContainer<*>
                val mainSourceSet = sourceSets.getByName("main") as ExtensionAware
                val protoSourceSet = mainSourceSet.extensions.getByName("proto") as SourceDirectorySet

                protoSourceSet.setSrcDirs(listOf(processedProtosDir))

                // protobuf-gradle-plugin extracts well-known-type includes (wrappers.proto,
                // timestamp.proto, etc.) for Android from the variant's real compile classpath,
                // not from the "protobuf" configuration above. compileOnly keeps protobuf-java
                // off the runtime/APK classpath since generated code is plain Kotlin, not the
                // Java protobuf runtime.
                project.dependencies.add("compileOnly", "com.google.protobuf:protobuf-java:$PROTOBUF_JAVA_VERSION")
            }
        }

        // 4. Defer configuration that depends on specific task names.
        project.afterEvaluate {
            if (extension.protoDirs.isEmpty) {
                error("Kodegen: No proto directories configured. Add at least one with: kodegen { protoDirs.from(\"path/to/protos\") }")
            }

            val generateDebugProtoProvider = tasks.named<GenerateProtoTask>("generateDebugProto") {
                generateDescriptorSet = true
                descriptorSetOptions.path = descriptorSetFile.absolutePath
                descriptorSetOptions.includeImports = true
                descriptorSetOptions.includeSourceInfo = true
            }

            generateProtoKitTask.configure {
                dependsOn(generateDebugProtoProvider)
            }
        }
    }
}
