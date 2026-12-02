package com.example

import com.zentora.drop.model.DeviceSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class ExampleRobolectricTest {

    @Test
    fun `default transfer port is within valid TCP user port range`() {
        assertEquals(45888, DeviceSettings.DEFAULT_TRANSFER_PORT)
    }
}
