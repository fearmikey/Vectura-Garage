package com.fearmikey.garage.data.localnet

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNetworkAccessTest {

    private fun check(missing: Boolean, vararg nearby: Boolean) =
        LocalNetworkAccess.isMissingFromAllowedGroup(missing, nearby.toList())

    @Test
    fun `Bluetooth allowed before the update leaves only this permission missing`() {
        assertTrue(check(true, true, true))
        assertTrue(check(true, true, false))
    }

    @Test
    fun `nothing to repair when Nearby devices is off or the permission is granted`() {
        assertFalse(check(true, false, false))
        assertFalse(check(false, true, true))
    }
}
