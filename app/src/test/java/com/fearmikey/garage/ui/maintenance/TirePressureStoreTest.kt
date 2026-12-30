package com.fearmikey.garage.ui.maintenance

import com.fearmikey.garage.ui.util.UnitConverter
import com.fearmikey.garage.ui.util.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the log form stores for the measured pressures (discussion #188). */
class TirePressureStoreTest {
    private fun save(stored: String, unit: UnitSystem, shown: Boolean = true, edit: (String) -> String = { it }): String {
        val opened = UnitConverter.tirePressureForInput(stored, unit)
        return tirePressureToStore(edit(opened), opened, stored, shown, unit)
    }

    @Test
    fun `an unchanged save keeps the stored text in any unit`() {
        for (unit in UnitSystem.entries) for (stored in listOf("", "35 PSI", "35.5 psi", "2.4 bar", "2,45 bar", "240 kPa")) {
            assertEquals(stored, save(stored, unit))
        }
    }

    @Test
    fun `a typed number gets the user's unit and an emptied field is cleared`() {
        assertEquals("38 PSI", save("35 PSI", UnitSystem.IMPERIAL) { "38" })
        assertEquals("2.6 bar", save("35 PSI", UnitSystem.METRIC) { " 2.6 " })
        assertEquals("", save("35 PSI", UnitSystem.IMPERIAL) { "" })
    }

    @Test
    fun `another task keeps saved readings and stores none that were only typed`() {
        assertEquals("35 PSI", save("35 PSI", UnitSystem.IMPERIAL, shown = false) { "" })
        assertEquals("", save("", UnitSystem.IMPERIAL, shown = false) { "35" })
    }
}
