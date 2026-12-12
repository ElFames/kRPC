package es.fames.krpc.kodegen

import org.gradle.testfixtures.ProjectBuilder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class KodegenPluginTest {

    // com.google.protobuf (que aplica Kodegen) solo crea su configuración "protobuf" junto a un plugin
    // Java/Android; en uso real siempre hay uno (Android), aquí basta con "java".
    private val project = ProjectBuilder.builder().build().also {
        it.plugins.apply("java")
        it.plugins.apply(KodegenPlugin::class.java)
    }

    @Test
    fun `registers the code generation tasks`() {
        assertNotNull(project.tasks.findByName("processProtos"))
        assertTrue(project.tasks.getByName("generateKotlinClasses") is KotlinCodegenTask)
    }

    @Test
    fun `no longer registers anything iOS-specific (moved to es fames krpc ios bridge)`() {
        assertFalse(project.tasks.names.contains("generateIosGrpcTransport"))
    }

    @Test
    fun `generateImplementations defaults to true`() {
        assertEquals(true, project.extensions.getByType(KodegenExtension::class.java).generateImplementations.get())
    }
}
