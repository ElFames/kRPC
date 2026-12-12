package es.fames.krpc.ios.bridge

import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class KrpcIosBridgePluginTest {

    @Test
    fun `registers the transport task and the krpcIosBridge extension`() {
        val project = ProjectBuilder.builder().build()
        project.plugins.apply(KrpcIosBridgePlugin::class.java)

        assertTrue(project.tasks.getByName("generateIosGrpcTransport") is GenerateIosGrpcTransportTask)
        assertNotNull(project.extensions.findByType(KrpcIosBridgeExtension::class.java))
    }

    @Test
    fun `writes IosGrpcTransport swift next to the App entry point of the Xcode project`() {
        val root = Files.createTempDirectory("ios-bridge").toFile()
        val appDir = File(root, "iosApp/iosApp").apply { mkdirs() }
        File(root, "iosApp/iosApp.xcodeproj").mkdirs()
        File(appDir, "iOSApp.swift").writeText("import SwiftUI\n@main\nstruct iOSApp: App {}\n")

        val project = ProjectBuilder.builder().withProjectDir(root).build()
        project.plugins.apply(KrpcIosBridgePlugin::class.java)
        project.extensions.getByType(KrpcIosBridgeExtension::class.java).iosAppSearchDir.set(root.absolutePath)
        val task = project.tasks.getByName("generateIosGrpcTransport") as GenerateIosGrpcTransportTask

        task.generate()

        val swift = File(appDir, "Kodegen/IosGrpcTransport.swift")
        assertTrue(swift.exists(), "IosGrpcTransport.swift not generated")
        assertTrue("final class IosGrpcTransport" in swift.readText())
    }
}
