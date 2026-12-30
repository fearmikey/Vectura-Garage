package com.fearmikey.garage.ui.util

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.fearmikey.garage.R
import com.fearmikey.garage.data.local.entity.FuelTank
import com.fearmikey.garage.data.local.entity.TankFuel
import com.fearmikey.garage.data.local.entity.Vehicle

/** What a two-tank vehicle's tanks hold, as stored ([Vehicle.tank1Fuel], [Vehicle.tank2Fuel]). */
data class TankFuels(val main: String = "", val second: String = "") {
    fun of(tank: Int): String = if (FuelTank.of(tank) == FuelTank.SECOND) second else main
}

val Vehicle.tankFuels: TankFuels get() = TankFuels(tank1Fuel, tank2Fuel)

@get:StringRes
val TankFuel.labelRes: Int
    get() = when (this) {
        TankFuel.GASOLINE -> R.string.tank_fuel_gasoline
        TankFuel.DIESEL -> R.string.fuel_grade_diesel
        TankFuel.LPG -> R.string.tank_fuel_lpg
        TankFuel.CNG -> R.string.tank_fuel_cng
        TankFuel.E85 -> R.string.fuel_grade_e85
    }

/** Display text for a stored tank fuel: the preset's label or the text itself; empty when not set. */
@Composable
fun tankFuelLabel(stored: String): String = TankFuel.fromStored(stored)?.let { stringResource(it.labelRes) } ?: stored.trim()

/**
 * The name of a tank: its fuel ("LPG"), or its position ("Second tank") when no fuel is set or both
 * tanks hold the same one. [string] resolves a string resource.
 */
internal fun tankLabel(tank: Int, fuels: TankFuels, string: (Int) -> String): String {
    val fuel = fuels.of(tank).trim()
    if (fuel.isEmpty() || fuels.main.trim().equals(fuels.second.trim(), ignoreCase = true)) {
        return string(if (FuelTank.of(tank) == FuelTank.SECOND) R.string.tank_second else R.string.tank_main)
    }
    return TankFuel.fromStored(fuel)?.let { string(it.labelRes) } ?: fuel
}

@Composable
fun tankLabel(tank: Int, fuels: TankFuels): String {
    val names = mapOf(
        R.string.tank_main to stringResource(R.string.tank_main),
        R.string.tank_second to stringResource(R.string.tank_second),
    ) + TankFuel.entries.associate { it.labelRes to stringResource(it.labelRes) }
    return tankLabel(tank, fuels) { names.getValue(it) }
}

fun Context.tankLabel(tank: Int, fuels: TankFuels): String = tankLabel(tank, fuels) { getString(it) }
