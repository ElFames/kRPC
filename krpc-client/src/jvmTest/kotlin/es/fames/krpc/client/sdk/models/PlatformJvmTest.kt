package es.fames.krpc.client.sdk.models

import kotlin.test.Test
import kotlin.test.assertEquals

class PlatformJvmTest {

    @Test
    fun `platform returns DESKTOP on the jvm target`() {
        assertEquals(Platform.DESKTOP, platform())
    }
}
