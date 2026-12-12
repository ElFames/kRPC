package es.fames.krpc.client.sdk.models

import kotlin.test.Test
import kotlin.test.assertEquals

class PlatformIosTest {

    @Test
    fun `platform returns IOS on the ios target`() {
        assertEquals(Platform.IOS, platform())
    }
}
