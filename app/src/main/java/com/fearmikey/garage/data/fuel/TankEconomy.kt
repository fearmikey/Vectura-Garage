package com.fearmikey.garage.data.fuel

import com.fearmikey.garage.data.local.entity.FuelRecord
import com.fearmikey.garage.data.local.entity.FuelTank

/** Economy of one tank of a vehicle with two; the averages are null until a segment is complete. */
data class TankStats(
    val tank: Int,
    val entries: List<FuelEconomyEntry>,
) {
    val averageMpg: Double? get() = FuelEconomyCalculator.averageMpg(entries)
    val bestMpg: Double? get() = FuelEconomyCalculator.bestMpg(entries)
    val worstMpg: Double? get() = FuelEconomyCalculator.worstMpg(entries)
}

/**
 * Fuel figures for a vehicle with two tanks (discussion #185). Vectura Garage Server has the same rules.
 *
 * Nothing records which fuel was being burned, so a tank's economy counts every mile between its full
 * tanks, including those driven on the other fuel. The figures look better than the real consumption
 * when fuels are mixed, the screens say so, and the two are never averaged into one. What is exact in
 * the long run is the cost of both fuels per mile ([costPerMile]).
 */
object TankEconomy {

    /** Both tanks' figures, main tank first, from [FuelEconomyCalculator.entriesFor] of a two-tank vehicle. */
    fun stats(entries: List<FuelEconomyEntry>): List<TankStats> =
        FuelTank.ALL.map { tank -> TankStats(tank, entries.filter { FuelTank.of(it.record.tank) == tank }) }

    /** The tank of the latest fill-up (by date, then odometer); the main tank when there is none. */
    fun lastUsedTank(records: List<FuelRecord>): Int =
        FuelTank.of(records.maxWithOrNull(compareBy<FuelRecord> { it.date }.thenBy { it.mileage })?.tank ?: FuelTank.MAIN)

    /**
     * Stretches (from, to) between neighboring fill-ups of either tank that are too long to have been
     * driven without one, by [FuelEconomyCalculator.isOdometerGap]. Judged on both tanks together,
     * because thousands of miles between two gasoline fill-ups are normal while driving on LPG.
     */
    fun odometerGaps(records: List<FuelRecord>): List<Pair<Double, Double>> {
        val stops = records.map { it.mileage }.distinct().sorted().zipWithNext()
        val miles = stops.map { (from, to) -> to - from }
        return stops.filterIndexed { i, _ ->
            FuelEconomyCalculator.isOdometerGap(miles[i], miles.filterIndexed { j, _ -> j != i })
        }
    }

    /**
     * Cost of both fuels per mile: everything paid after the first stop, divided by the miles since
     * it. Stretches ending at a missed fill-up or across an odometer gap are left out with their cost.
     * Null without a measurable distance or cost.
     */
    fun costPerMile(records: List<FuelRecord>): Double? {
        val stops = records.groupBy { it.mileage }.toSortedMap().toList()
        val gaps = odometerGaps(records).toSet()
        var miles = 0.0
        var cost = 0.0
        stops.zipWithNext { (from, _), (to, fillUps) ->
            if (((from to to) !in gaps) && fillUps.none { it.missedFuelUp }) {
                miles += to - from
                cost += fillUps.sumOf { it.totalCost }
            }
        }
        return (cost / miles).takeIf { (miles > 0.0) && (cost > 0.0) }
    }
}
