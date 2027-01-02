package com.bazaarflipper

import com.bazaarflipper.client.BazaarClientController
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class V034ChatNotificationCleanupTest {
    @Test
    fun `82 engine chat notifications only allow critical ALERT messages and mute routine INFO and WARN`() {
        assertTrue(BazaarClientController.shouldEmitEngineNotificationInChat("ALERT"))
        assertTrue(BazaarClientController.shouldEmitEngineNotificationInChat("alert"))
        assertFalse(BazaarClientController.shouldEmitEngineNotificationInChat("INFO"))
        assertFalse(BazaarClientController.shouldEmitEngineNotificationInChat("WARN"))
        assertFalse(BazaarClientController.shouldEmitEngineNotificationInChat("ERROR"))
    }
}
