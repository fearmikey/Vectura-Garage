package com.fearmikey.garage.data.fuel

import com.fearmikey.garage.data.local.entity.ChargerVendorType
import com.fearmikey.garage.data.local.entity.ChargingRecord
import com.fearmikey.garage.ui.util.UnitConverter

/**
 * The drive between two charging sessions, anchored on the session ([record]) that ended it.
 * [kwhUsed] is an estimate of the charger energy that drive took (see [ChargingCalculator.entriesFor]),
 * not the energy the session added.
 */
data class ChargingEfficiencyEntry(
    val record: ChargingRecord,
    val milesDriven: Double,
    val kwhUsed: Double,
) {
    /** The share of the session's cost that covers [kwhUsed], at the session's own price per kWh. */
    val costUsed: Double get() = if (record.kwhAdded > 0.0) record.totalCost * kwhUsed / record.kwhAdded else 0.0

    /** Efficiency in Watt-hours per mile. */
    val whPerMi: Double get() = (kwhUsed * 1000.0) / milesDriven

    /** Miles per gallon gasoline equivalent (EPA standard: 33.7 kWh = 1 gallon gasoline). */
    val mpge: Double get() = (milesDriven / kwhUsed) * 33.7
}

data class BatteryHealthPoint(
    val date: Long,
    val mileage: Double,
    val rangeAt100: Int,
)

data class BatteryHealthSummary(
    val initialRangeAt100: Int? = null,
    val currentRangeAt100: Int? = null,
    val capacityRetentionPercent: Double? = null,
    val degradationPercent: Double? = null,
    val history: List<BatteryHealthPoint> = emptyList(),
)

object ChargingCalculator {

    /**
     * Standard EPA energy equivalency: 1 gallon of gasoline = 33.7 kWh.
     */
    const val KWH_PER_GALLON_GASOLINE = 33.7

    /**
     * One entry per drive between two consecutive charging sessions, in odometer order.
     *
     * EVs are rarely charged back to the same level, so the energy a session added isn't what the
     * drive before it used (issue #179). The drive used the battery % between the previous session's
     * end and this session's start. This session shows what one battery % costs at the charger (kWh
     * added / % gained), so energy used = % used x kWh per %. No battery capacity is needed, and
     * charging losses stay included as in the logged kWh. When the battery went back to exactly the
     * previous end %, this equals the kWh added.
     *
     * A drive is left out when the percentages can't tell what it used: the session doesn't gain any
     * %, or it starts at or above the previous end % (a charge in between was never logged, or the
     * drive was too short to move the whole-number %).
     */
    fun entriesFor(records: List<ChargingRecord>): List<ChargingEfficiencyEntry> {
        // Sessions at the same odometer reading go by date, so the last one's end % starts the next drive.
        val sorted = records.sortedWith(compareBy({ it.mileage }, { it.date }, { it.id }))
        if (sorted.size < 2) return emptyList()

        val entries = mutableListOf<ChargingEfficiencyEntry>()
        for (i in 1 until sorted.size) {
            val prev = sorted[i - 1]
            val curr = sorted[i]
            val milesDriven = curr.mileage - prev.mileage
            val percentUsed = prev.batteryPercentEnd - curr.batteryPercentStart
            val percentGained = curr.batteryPercentEnd - curr.batteryPercentStart
            if ((milesDriven > 0) && (curr.kwhAdded > 0.0) && (percentUsed > 0) && (percentGained > 0)) {
                entries.add(ChargingEfficiencyEntry(curr, milesDriven, curr.kwhAdded * percentUsed / percentGained))
            }
        }
        return entries
    }

    /** Overall average Wh/mi across all calculated entries. */
    fun averageWhPerMi(entries: List<ChargingEfficiencyEntry>): Double? {
        if (entries.isEmpty()) return null
        val totalMiles = entries.sumOf { it.milesDriven }
        val totalKwh = entries.sumOf { it.kwhUsed }
        return if (totalMiles > 0) (totalKwh * 1000.0) / totalMiles else null
    }

    /** Overall average kWh/100km across all calculated entries. */
    fun averageKwhPer100Km(entries: List<ChargingEfficiencyEntry>): Double? {
        if (entries.isEmpty()) return null
        val totalMiles = entries.sumOf { it.milesDriven }
        val totalKwh = entries.sumOf { it.kwhUsed }
        val totalKm = totalMiles * UnitConverter.KM_PER_MILE
        return if (totalKm > 0) (totalKwh / totalKm) * 100.0 else null
    }

    /** Overall average MPGe across all calculated entries. */
    fun averageMpge(entries: List<ChargingEfficiencyEntry>): Double? {
        if (entries.isEmpty()) return null
        val totalMiles = entries.sumOf { it.milesDriven }
        val totalKwh = entries.sumOf { it.kwhUsed }
        return if (totalKwh > 0.0) (totalMiles / totalKwh) * KWH_PER_GALLON_GASOLINE else null
    }

    /**
     * Summarizes battery health degradation trend from charging records that recorded 100% SoC range.
     */
    fun computeBatteryHealth(records: List<ChargingRecord>): BatteryHealthSummary {
        val history = records.asSequence()
            .filter { (it.estimatedRangeAt100 != null) && (it.estimatedRangeAt100 > 0) }
            .sortedBy { it.date }
            .map { BatteryHealthPoint(it.date, it.mileage, it.estimatedRangeAt100!!) }
            .toList()

        if (history.isEmpty()) return BatteryHealthSummary()

        val initial = history.first().rangeAt100
        val current = history.last().rangeAt100
        val retention = if (initial > 0) (current.toDouble() / initial.toDouble()) * 100.0 else 100.0
        val degradation = (100.0 - retention).coerceAtLeast(0.0)

        return BatteryHealthSummary(
            initialRangeAt100 = initial,
            currentRangeAt100 = current,
            capacityRetentionPercent = retention,
            degradationPercent = degradation,
            history = history,
        )
    }

    /**
     * Price per kWh of the most recent home charge that has both energy and cost, used as the
     * default price for a new charge (home electricity rates rarely change between sessions).
     * Returns null when no such charge exists.
     */
    fun lastHomePricePerKwh(records: List<ChargingRecord>): Double? =
        records
            .filter { (it.vendorType == ChargerVendorType.HOME) && (it.kwhAdded > 0.0) && (it.totalCost > 0.0) }
            .maxByOrNull { it.date }
            ?.let { it.totalCost / it.kwhAdded }
}
