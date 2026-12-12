package es.fames.krpc.kodegen

import com.google.protobuf.DescriptorProtos
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.FileInputStream

/**
 * A custom Gradle task that generates Kotlin code from a protobuf descriptor set.
 */
abstract class KotlinCodegenTask : DefaultTask() {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val descriptorSet: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @get:Input
    abstract val generateImplementations: Property<Boolean>

    @TaskAction
    fun generate() {
        val descriptorSetFile = descriptorSet.get().asFile
        if (!descriptorSetFile.exists() || descriptorSetFile.length() == 0L) {
            logger.warn("Kodegen: Descriptor set file not found or empty. Skipping generation.")
            return
        }

        FileInputStream(descriptorSetFile).use { fis ->
            val descriptorSetProto = DescriptorProtos.FileDescriptorSet.parseFrom(fis)
            KotlinCodegen(
                descriptorSet = descriptorSetProto,
                outputDir = outputDirectory.get().asFile,
                generateImplementations = generateImplementations.get()
            ).generate()
        }
    }
}
