package com.fearmikey.garage.ui.util

/**
 * How fuel economy is shown. Economy is always computed in US mpg; [fromMpg] turns that (including
 * averages, which are averaged before converting) into the displayed number.
 *
 * Metric users pick L/100km or km/L (issue #167); that choice has no effect in the mpg systems. EV
 * energy use has its own units and doesn't use this.
 */
enum class FuelEconomyUnit(val label: String, val higherIsBetter: Boolean) {
    MPG_US("mpg", higherIsBetter = true),
    MPG_UK("mpg", higherIsBetter = true),
    LITERS_PER_100KM("L/100km", higherIsBetter = false),
    KM_PER_LITER("km/L", higherIsBetter = true);

    /** [mpg] (US) in this unit, or null when it isn't a positive number. */
    fun fromMpg(mpg: Double): Double? {
        if (!(mpg > 0.0)) return null
        return when (this) {
            MPG_US -> mpg
            MPG_UK -> mpg * UnitConverter.US_MPG_TO_UK_MPG_FACTOR
            LITERS_PER_100KM -> UnitConverter.mpgToLitersPer100Km(mpg)
            KM_PER_LITER -> UnitConverter.mpgToKmPerLiter(mpg)
        }
    }

    companion object {
        /** Stored and synced values of the metric choice (DataStore and Garage Server key `fuel_economy_unit`). */
        const val SETTING_L_100KM = "l_100km"
        const val SETTING_KM_L = "km_l"
        val METRIC_SETTINGS = listOf(SETTING_L_100KM, SETTING_KM_L)

        /** The unit to show for [unitSystem] with the stored metric choice (unknown = L/100km, the default). */
        fun of(unitSystem: UnitSystem, metricSetting: String?): FuelEconomyUnit = when (unitSystem) {
            UnitSystem.IMPERIAL -> MPG_US
            UnitSystem.UK_MIXED -> MPG_UK
            UnitSystem.METRIC -> if (metricSetting == SETTING_KM_L) KM_PER_LITER else LITERS_PER_100KM
        }
    }
}
