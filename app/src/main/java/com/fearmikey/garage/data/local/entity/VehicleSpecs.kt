package com.fearmikey.garage.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.google.gson.annotations.SerializedName

/**
 * A user-defined spec row (e.g. "Chain size" → "520") on the Specs tab.
 *
 * [group] is the Specs tab section the row belongs to (issue #134): one of the stable,
 * untranslated keys in [CustomSpecGroup], `custom:<name>` for a group the user made (issue #168), or null
 * for "no explicit group" (rows saved before groups existed, hand-typed rows). [subgroup] is the user's own
 * name for a part of that group. Rows are shown in list order. Both live inside the existing `customSpecs`
 * JSON column, so there's no schema change; Gson omits nulls, so rows without them serialize exactly as
 * before. The contract shared with Vectura Garage Server is DECISIONS D21.
 */
data class CustomSpec(
    @SerializedName("label") val label: String = "",
    @SerializedName("value") val value: String = "",
    @SerializedName("group") val group: String? = null,
    @SerializedName("subgroup") val subgroup: String? = null,
)

/** Stable keys for [CustomSpec.group]. Never translate or rename: they're stored and synced. */
object CustomSpecGroup {
    const val ENGINE = "engine"
    const val WHEELS = "wheels"
    const val BATTERY = "battery"
    const val ELECTRICAL = "electrical"
    const val WEIGHTS = "weights"
    const val BODY = "body"
    const val MANUFACTURING = "manufacturing"
    const val OTHER = "other"

    /** Prefix of a user-made group's key, so a group named "engine" is never the fixed [ENGINE]. */
    private const val CUSTOM_PREFIX = "custom:"

    /** Every fixed key, in the order the Specs tab and editor show them. */
    val all: List<String> = listOf(ENGINE, WHEELS, BATTERY, ELECTRICAL, WEIGHTS, BODY, MANUFACTURING, OTHER)

    /** The key of the user-made group called [name]. */
    fun custom(name: String): String = CUSTOM_PREFIX + name.trim()

    /** The name of a user-made group, or null when [raw] is a fixed, unknown or blank key. */
    fun customName(raw: String?): String? =
        raw?.trim()?.takeIf { it.startsWith(CUSTOM_PREFIX) }?.removePrefix(CUSTOM_PREFIX)?.trim()?.ifEmpty { null }

    /** [raw] as a fixed key (trimmed, case-insensitive) or a user-made group's key; null when blank or unknown. */
    fun parse(raw: String?): String? = customName(raw)?.let(::custom) ?: raw?.trim()?.lowercase()?.takeIf { it in all }
}

/**
 * Extended vehicle specs, initially decoded from NHTSA's vPIC VIN decode API and
 * editable by the user from the Specs tab (the decode often comes back sparse,
 * e.g. for motorcycles). Kept as a separate 1:1 table (rather than more columns
 * on [Vehicle]); not every vehicle will have one.
 *
 * Fields are free text, displayed mostly as-is; see
 * `VehicleRepository.cleanSpec` for how placeholder values like
 * "Not Applicable" are filtered out before being stored here.
 */
@Entity(
    tableName = "vehicle_specs",
    foreignKeys = [
        ForeignKey(
            entity = Vehicle::class,
            parentColumns = ["id"],
            childColumns = ["vehicleId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("uuid")],
)
data class VehicleSpecs(
    @PrimaryKey val vehicleId: Long,
    val engineCylinders: String? = null,
    val displacementL: String? = null,
    val engineHp: String? = null,
    val fuelType: String? = null,
    val fuelTypeSecondary: String? = null,
    val electrificationLevel: String? = null,
    val transmissionStyle: String? = null,
    val transmissionSpeeds: String? = null,
    val bodyClass: String? = null,
    val doors: String? = null,
    val gvwr: String? = null,
    val series: String? = null,
    val vehicleType: String? = null,
    val plantCity: String? = null,
    val plantState: String? = null,
    val plantCountry: String? = null,
    val manufacturer: String? = null,
    val trailerBrakedCapacity: String? = null,
    val trailerUnbrakedCapacity: String? = null,
    val gcwr: String? = null,
    val curbWeight: String? = null,
    @ColumnInfo(defaultValue = "[]")
    val customSpecs: List<CustomSpec> = emptyList(),
    /** Sync key shared with Garage Server (see SyncSchema); filled in by database triggers. */
    @ColumnInfo(defaultValue = "")
    val uuid: String = "",
    /** Last local change, epoch ms; stamped by database triggers (see SyncSchema). */
    @ColumnInfo(defaultValue = "0")
    val updatedAt: Long = 0,
) {
    /** True when every field is null/blank, i.e. nothing worth showing on the Specs tab. */
    fun isEmpty(): Boolean = listOf(
        engineCylinders, displacementL, engineHp, fuelType, fuelTypeSecondary, electrificationLevel,
        transmissionStyle, transmissionSpeeds, bodyClass, doors, gvwr, series, vehicleType,
        plantCity, plantState, plantCountry, manufacturer, trailerBrakedCapacity,
        trailerUnbrakedCapacity, gcwr, curbWeight,
    ).all { it.isNullOrBlank() } && customSpecs.all { it.label.isBlank() && it.value.isBlank() }

    /** Evaluates whether this vehicle is an Electric Vehicle (EV), PHEV, or Hybrid. */
    fun isEvOrPhev(): Boolean {
        val ft1 = fuelType?.lowercase().orEmpty()
        val ft2 = fuelTypeSecondary?.lowercase().orEmpty()
        val el = electrificationLevel?.lowercase().orEmpty()
        val combined = "$ft1 $ft2 $el"
        return combined.contains("electric") ||
            combined.contains("electricity") ||
            combined.contains("bev") ||
            combined.contains("phev") ||
            combined.contains("plug-in") ||
            combined.contains("hybrid") ||
            combined.contains("hev")
    }

    /** Evaluates whether this vehicle is a pure Battery Electric Vehicle (BEV) without an ICE engine. */
    fun isPureEv(): Boolean {
        val ft1 = fuelType?.lowercase().orEmpty()
        val ft2 = fuelTypeSecondary?.lowercase().orEmpty()
        val el = electrificationLevel?.lowercase().orEmpty()
        val combined = "$ft1 $ft2 $el"
        val hasGas = combined.contains("gasoline") || combined.contains("diesel") ||
            combined.contains("flex") || (engineCylinders?.isNotBlank() == true && engineCylinders != "0")
        return (combined.contains("electric") || combined.contains("bev")) &&
            !hasGas && !combined.contains("phev") && !combined.contains("hybrid")
    }
}
