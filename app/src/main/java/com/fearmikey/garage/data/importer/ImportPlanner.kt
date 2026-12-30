package com.fearmikey.garage.data.importer

import com.fearmikey.garage.data.local.entity.FuelRecord
import com.fearmikey.garage.data.local.entity.FuelTank
import com.fearmikey.garage.data.local.entity.MaintenanceRecord
import com.fearmikey.garage.ui.util.UnitConverter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs

/** User choices that turn a [ParsedImport] into records. */
data class ImportOptions(
    val distanceUnit: ImportDistanceUnit,
    val volumeUnit: ImportVolumeUnit,
    /** Also import running costs and unknown cost types (insurance, tax, tolls...) as "Other" maintenance. */
    val includeOtherCosts: Boolean = false,
)

/** What an import would add, after unit conversion and duplicate removal. */
data class ImportPlan(
    val fuelRecords: List<FuelRecord>,
    val maintenanceRecords: List<MaintenanceRecord>,
    /** Rows that match a record already in Garage (or an earlier row in the same file). */
    val duplicateCount: Int,
    /** Cost rows left out because they are not maintenance and [ImportOptions.includeOtherCosts] is off. */
    val otherCostCount: Int,
    val skippedCount: Int,
    /**
     * Tank per id of fill-ups already in Garage that had none recorded and that the file names. Only
     * the tank is written; a tank that is already recorded, by hand or by an import, never changes.
     */
    val tankUpdates: Map<Long, Int> = emptyMap(),
    /** The file's vehicle when it has a second tank and the target vehicle doesn't: turns it on. */
    val secondTank: SourceVehicle? = null,
) {
    /** Nothing would change: no new records, no tank to fill in and no second tank to turn on. */
    val isEmpty: Boolean get() = fuelRecords.isEmpty() && maintenanceRecords.isEmpty() &&
        tankUpdates.isEmpty() && (secondTank == null)
}

/**
 * Converts parsed rows to Garage's canonical units (miles, US gallons) and drops duplicates, so importing
 * the same file twice adds nothing the second time. Pure logic, unit tested.
 */
object ImportPlanner {
    private const val UK_GALLON_IN_US_GALLONS = 4.54609 / UnitConverter.LITERS_PER_GALLON

    fun toMiles(value: Double, unit: ImportDistanceUnit): Double = when (unit) {
        ImportDistanceUnit.MILES -> value
        ImportDistanceUnit.KILOMETERS -> UnitConverter.kmToMiles(value)
    }

    fun toUsGallons(value: Double, unit: ImportVolumeUnit): Double = when (unit) {
        ImportVolumeUnit.US_GALLONS -> value
        ImportVolumeUnit.LITERS -> UnitConverter.litersToGallons(value)
        ImportVolumeUnit.UK_GALLONS -> value * UK_GALLON_IN_US_GALLONS
    }

    fun plan(
        parsed: ParsedImport,
        vehicleId: Long,
        options: ImportOptions,
        existingFuel: List<FuelRecord>,
        existingMaintenance: List<MaintenanceRecord>,
        zone: ZoneId = ZoneId.systemDefault(),
        /** The vehicle to import into already has its second tank turned on. */
        targetHasSecondTank: Boolean = false,
    ): ImportPlan {
        fun millis(date: LocalDate) = date.atStartOfDay(zone).toInstant().toEpochMilli()
        fun day(millis: Long) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

        var duplicates = 0
        val fuelSeen = existingFuel.toMutableList()
        val newFuel = mutableListOf<FuelRecord>()
        val tankUpdates = mutableMapOf<Long, Int>()
        // Tank of the file row each seen fill-up was matched to, by index in fuelSeen.
        val claimed = mutableMapOf<Int, Int>()
        for (row in parsed.fuel) {
            val miles = toMiles(row.odometer, options.distanceUnit)
            val gallons = toUsGallons(row.quantity, options.volumeUnit)
            // One stop can fill both tanks with the same amount: a fill-up already matched to the
            // file's other tank is not this one.
            val match = fuelSeen.indices.filter { i ->
                val it = fuelSeen[i]
                day(it.date) == row.date && abs(it.mileage - miles) < 1.0 && abs(it.gallons - gallons) < 0.02 &&
                    (claimed[i] ?: row.tank) == row.tank
            }.let { matches -> matches.firstOrNull { fuelSeen[it].tank == row.tank } ?: matches.firstOrNull() }
            if (match != null) {
                claimed[match] = row.tank
                val existing = fuelSeen[match]
                if ((existing.id != 0L) && (existing.tank == FuelTank.UNSET) && (row.tank != FuelTank.UNSET)) {
                    tankUpdates[existing.id] = row.tank
                }
                duplicates++
                continue
            }
            val record = FuelRecord(
                vehicleId = vehicleId,
                date = millis(row.date),
                mileage = miles,
                gallons = gallons,
                totalCost = row.totalCost,
                pricePerGallon = if (gallons > 0) row.totalCost / gallons else 0.0,
                isFullTank = row.isFullTank,
                fuelGrade = row.fuelGrade,
                notes = row.notes,
                tank = row.tank,
            )
            newFuel += record
            claimed[fuelSeen.size] = row.tank
            fuelSeen += record
        }

        var otherCosts = 0
        val maintenanceSeen = existingMaintenance.toMutableList()
        val newMaintenance = mutableListOf<MaintenanceRecord>()
        for (row in parsed.costs) {
            if (!row.isMaintenance && !options.includeOtherCosts) {
                otherCosts++
                continue
            }
            val isDuplicate = maintenanceSeen.any {
                day(it.date) == row.date && abs(it.cost - row.cost) < 0.005 &&
                    it.description.trim().equals(row.description.trim(), ignoreCase = true)
            }
            if (isDuplicate) {
                duplicates++
                continue
            }
            val record = MaintenanceRecord(
                vehicleId = vehicleId,
                date = millis(row.date),
                mileage = toMiles(row.odometer, options.distanceUnit),
                description = row.description,
                cost = row.cost,
                category = row.category,
            )
            newMaintenance += record
            maintenanceSeen += record
        }

        return ImportPlan(
            fuelRecords = newFuel,
            maintenanceRecords = newMaintenance,
            duplicateCount = duplicates,
            otherCostCount = otherCosts,
            skippedCount = parsed.skipped.size,
            tankUpdates = tankUpdates,
            secondTank = parsed.vehicle?.takeIf { it.hasSecondTank && !targetHasSecondTank },
        )
    }
}
