package com.fearmikey.garage.data.local.entity

import com.google.gson.annotations.SerializedName

/**
 * One row of a vehicle's voltage table (issue #168): at [volts] the battery is at [percent] (0-100).
 * Stored as JSON in [Vehicle.batteryVoltageTable] and synced, so the serialized names must not change.
 * The contract shared with Vectura Garage Server is DECISIONS D22.
 */
data class VoltagePoint(
    @SerializedName("volts") val volts: Double = 0.0,
    @SerializedName("percent") val percent: Int = 0,
)
