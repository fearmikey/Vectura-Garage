package com.fearmikey.garage.ui.util

import com.fearmikey.garage.R
import org.junit.Assert.assertEquals
import org.junit.Test

class TankLabelsTest {
    private val names = mapOf(
        R.string.tank_main to "Main tank", R.string.tank_second to "Second tank",
        R.string.tank_fuel_gasoline to "Gasoline", R.string.tank_fuel_lpg to "LPG",
    )

    private fun labels(main: String, second: String) =
        listOf(0, 1, 2).map { tankLabel(it, TankFuels(main, second)) { id -> names.getValue(id) } }

    @Test
    fun `a tank is named by its fuel, or by its position when that doesn't tell them apart`() {
        assertEquals(listOf("Gasoline", "Gasoline", "LPG"), labels("GASOLINE", "LPG"))
        assertEquals(listOf("Main tank", "Main tank", "LPG"), labels("", "LPG"))
        assertEquals(listOf("Main tank", "Main tank", "Second tank"), labels("LPG", "LPG"))
        assertEquals(listOf("Main tank", "Main tank", "Second tank"), labels("", ""))
        assertEquals(listOf("Biogas", "Biogas", "LPG"), labels("Biogas", "LPG"))
    }
}
