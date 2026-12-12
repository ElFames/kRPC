package es.fames.krpc.ios.bridge

import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GenerateIosGrpcTransportTaskTest {

    private val root: File = Files.createTempDirectory("ios-bridge").toFile()

    private fun xcodeProject(path: String, appSource: String): File {
        val projectDir = File(root, path).apply { mkdirs() }
        File(projectDir, "iosApp.xcodeproj").mkdirs()
        return File(projectDir, "iosApp/iOSApp.swift").apply {
            parentFile.mkdirs()
            writeText(appSource)
        }
    }

    private fun runTask() {
        val project = ProjectBuilder.builder().withProjectDir(root).build()
        project.plugins.apply(KrpcIosBridgePlugin::class.java)
        project.extensions.getByType(KrpcIosBridgeExtension::class.java).iosAppSearchDir.set(root.absolutePath)
        (project.tasks.getByName("generateIosGrpcTransport") as GenerateIosGrpcTransportTask).generate()
    }

    private val provideLine = "GrpcTransportProvider.shared.provide(factory: { IosGrpcTransport() })"

    @Test
    fun `adds the ComposeApp import and an init that provides the transport`() {
        val app = xcodeProject("iosApp", "import SwiftUI\n\n@main\nstruct iOSApp: App {\n    var body: some Scene { WindowGroup { ContentView() } }\n}\n")

        runTask()

        val lines = app.readLines()
        assertEquals("import ComposeApp", lines[1])
        assertTrue(lines.any { it.trim() == "init() {" }, app.readText())
        assertTrue(lines.any { it.trim() == provideLine }, app.readText())
    }

    @Test
    fun `reuses an existing init`() {
        val app = xcodeProject(
            "iosApp",
            "import SwiftUI\nimport ComposeApp\n\n@main\nstruct iOSApp: App {\n    init() {\n        setUp()\n    }\n}\n",
        )

        runTask()

        val text = app.readText()
        assertEquals(1, Regex("init\\(\\)").findAll(text).count(), text)
        assertTrue(text.indexOf(provideLine) < text.indexOf("setUp()"), text)
        assertEquals(1, Regex("import ComposeApp").findAll(text).count(), text)
    }

    @Test
    fun `running twice doesn't duplicate anything`() {
        val app = xcodeProject("iosApp", "import SwiftUI\n\n@main\nstruct iOSApp: App {\n}\n")

        runTask()
        val once = app.readText()
        runTask()

        assertEquals(once, app.readText())
        assertEquals(1, Regex(Regex.escape(provideLine)).findAll(app.readText()).count())
    }

    @Test
    fun `writes the transport into a Kodegen folder next to the App file`() {
        val app = xcodeProject("iosApp", "import SwiftUI\n@main\nstruct iOSApp: App {}\n")

        runTask()

        val swift = File(app.parentFile, "Kodegen/IosGrpcTransport.swift").readText()
        assertTrue("import GRPC" in swift)
        assertTrue("final class IosGrpcTransport: NSObject, GrpcTransport" in swift)
    }

    @Test
    fun `the shallowest Xcode project wins`() {
        val deep = xcodeProject("samples/nested/iosApp", "import SwiftUI\n@main\nstruct DeepApp: App {}\n")
        val shallow = xcodeProject("iosApp", "import SwiftUI\n@main\nstruct iOSApp: App {}\n")

        runTask()

        assertTrue(File(shallow.parentFile, "Kodegen/IosGrpcTransport.swift").exists())
        assertFalse(File(deep.parentFile, "Kodegen").exists())
    }

    @Test
    fun `build and dependency folders are not searched`() {
        xcodeProject("build/iosApp", "import SwiftUI\n@main\nstruct BuildApp: App {}\n")
        xcodeProject("Pods/iosApp", "import SwiftUI\n@main\nstruct PodsApp: App {}\n")

        assertFailsWith<IllegalStateException> { runTask() }
    }

    @Test
    fun `fails with a hint when there is no Xcode project`() {
        val error = assertFailsWith<IllegalStateException> { runTask() }

        assertTrue("iosAppSearchDir" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `fails when the Xcode project has no App entry point`() {
        File(root, "iosApp/iosApp.xcodeproj").mkdirs()
        File(root, "iosApp/iosApp/Other.swift").apply { parentFile.mkdirs(); writeText("struct Other {}\n") }

        val error = assertFailsWith<IllegalStateException> { runTask() }

        assertTrue("App protocol" in error.message.orEmpty(), error.message)
    }
}
