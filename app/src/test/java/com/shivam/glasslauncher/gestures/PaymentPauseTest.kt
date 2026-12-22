package com.shivam.glasslauncher.gestures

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
        assertFalse(left("com.android.settings"))
        assertFalse(left(null))
    }

    @Test fun `another app is leaving it`() = assertTrue(left("com.whatsapp"))
}
