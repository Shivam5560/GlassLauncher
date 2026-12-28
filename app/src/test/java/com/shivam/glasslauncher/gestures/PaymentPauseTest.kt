package com.shivam.glasslauncher.gestures

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentPauseTest {
    private fun left(front: String?, launchable: Boolean = true) =
        GestureGuard.hasLeftPayment(front, launchable, setOf("com.phonepe.app"), "com.shivam.glasslauncher")

    @Test fun `screens that come up over a payment are not leaving it`() {
        assertFalse(left("com.phonepe.app"))
        assertFalse(left("com.google.android.permissioncontroller", launchable = false))
        assertFalse(left("com.google.android.gms", launchable = false))
        assertFalse(left(null))
    }

    @Test fun `the phone's PIN screen belongs to the payment, the rest of Settings is leaving it`() {
        assertTrue(GestureGuard.isPinScreen("com.android.settings.password.ConfirmDeviceCredentialActivity\$InternalActivity"))
        assertTrue(GestureGuard.isPinScreen("com.android.settings.MiuiConfirmCommonPassword"))
        assertFalse(GestureGuard.isPinScreen("com.android.settings.SubSettings"))
        assertFalse(GestureGuard.isPinScreen("com.phonepe.app.ConfirmPaymentActivity"))
        assertFalse(GestureGuard.isPinScreen(null))
        assertTrue(left("com.android.settings"))
    }

    @Test fun `another app is leaving it`() = assertTrue(left("com.whatsapp"))

    @Test fun `an app waits only if the payment was opened from it`() {
        val self = "com.shivam.glasslauncher"
        fun waiting(vararg resumed: String) = GestureGuard.waitingApp(resumed.toList(), self) { it == "com.shop" }
        assertEquals("com.shop", waiting(self, "com.shop", "com.phonepe.app"))
        assertEquals("com.shop", waiting(self, "com.shop", "com.android.intentresolver", "com.phonepe.app"))
        assertEquals(null, waiting("com.shop", self, "com.phonepe.app"))
        assertEquals(null, waiting("com.phonepe.app"))
    }

    @Test fun `back where the payment started is over at once, a glance elsewhere is not`() {
        assertEquals(1, GestureGuard.looksUntilOver("com.shop", cameFrom = "com.shop"))
        assertEquals(8, GestureGuard.looksUntilOver("com.messages", cameFrom = "com.shop"))
        assertEquals(8, GestureGuard.looksUntilOver(null, cameFrom = null))
    }
}
