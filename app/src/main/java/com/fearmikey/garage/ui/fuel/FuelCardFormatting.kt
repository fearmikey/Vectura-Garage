package com.fearmikey.garage.ui.fuel

import com.fearmikey.garage.ui.util.FuelEconomyUnit
import com.fearmikey.garage.ui.util.UnitConverter
import com.fearmikey.garage.ui.util.UnitSystem
import com.fearmikey.garage.ui.util.formatMoneyPerUnit
import com.fearmikey.garage.ui.util.toDisplayMileage

/**
 * Distance since the previous fill-up, e.g. "+400 km" (issue #193). The difference of the two readings
 * as the cards show them, so it always matches what subtracting them by hand gives.
 */
internal fun formatDistanceSincePrevious(previousMiles: Double, miles: Double, unitSystem: UnitSystem): String {
    val distance = UnitConverter.displayDistanceValue(miles, unitSystem) -
        UnitConverter.displayDistanceValue(previousMiles, unitSystem)
    // No-break space: at large text sizes the unit moves to the next line with its number.
    return "+${distance.toDisplayMileage()}\u00A0${unitSystem.distanceUnit}"
}

/** Economy of a full-tank segment with its fuel cost per distance when known, e.g. "10.0 km/L · $12.000/km". */
internal fun formatSegmentFigures(
    mpg: Double,
    costPerMile: Double?,
    unitSystem: UnitSystem,
    economyUnit: FuelEconomyUnit,
    currencySymbol: String,
): String {
    val economy = UnitConverter.formatFuelEconomy(mpg, economyUnit)
    if (costPerMile == null) return economy
    val perUnit = if (unitSystem == UnitSystem.METRIC) costPerMile / UnitConverter.KM_PER_MILE else costPerMile
    return "$economy · ${formatMoneyPerUnit(perUnit, currencySymbol, unitSystem.distanceUnit)}"
}
