package com.fearmikey.garage.ui.vehicle

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import com.fearmikey.garage.data.local.entity.CustomSpec
import com.fearmikey.garage.data.local.entity.VehicleSpecs

// Keep the Specs editor's edits in rememberSaveable. They save plain strings and numbers, not the classes themselves,
// so R8's renaming can't break them. SpecEditorSaversTest fails when a new column is missing here.

internal val vehicleSpecsSaver: Saver<VehicleSpecs, Any> = listSaver<VehicleSpecs, Any?>(
    save = { s ->
        listOf(
            s.vehicleId, s.uuid, s.updatedAt, ArrayList(s.customSpecs.flatMap { it.toSaved() }),
            s.engineCylinders, s.displacementL, s.engineHp, s.fuelType, s.fuelTypeSecondary, s.electrificationLevel,
            s.transmissionStyle, s.transmissionSpeeds, s.bodyClass, s.doors, s.gvwr, s.series, s.vehicleType,
            s.plantCity, s.plantState, s.plantCountry, s.manufacturer, s.trailerBrakedCapacity,
            s.trailerUnbrakedCapacity, s.gcwr, s.curbWeight,
        )
    },
    restore = { saved ->
        val values = saved.iterator()
        fun text() = values.next() as String?
        VehicleSpecs(
            vehicleId = values.next() as Long,
            uuid = values.next() as String,
            updatedAt = values.next() as Long,
            customSpecs = (values.next() as List<*>).chunked(CUSTOM_SPEC_SIZE).map(::customSpec),
            engineCylinders = text(),
            displacementL = text(),
            engineHp = text(),
            fuelType = text(),
            fuelTypeSecondary = text(),
            electrificationLevel = text(),
            transmissionStyle = text(),
            transmissionSpeeds = text(),
            bodyClass = text(),
            doors = text(),
            gvwr = text(),
            series = text(),
            vehicleType = text(),
            plantCity = text(),
            plantState = text(),
            plantCountry = text(),
            manufacturer = text(),
            trailerBrakedCapacity = text(),
            trailerUnbrakedCapacity = text(),
            gcwr = text(),
            curbWeight = text(),
        )
    },
)

/** Not a listSaver: that one doesn't save an empty list, so rows the user removed would come back. */
internal val specRowsSaver: Saver<List<SpecRow>, Any> = Saver(
    save = { rows -> ArrayList(rows.flatMap { listOf(it.id, it.group) + it.spec.toSaved() }) },
    restore = { saved ->
        (saved as List<*>).chunked(2 + CUSTOM_SPEC_SIZE).map { SpecRow(id = it[0] as Long, group = it[1] as String, spec = customSpec(it.drop(2))) }
    },
)

private const val CUSTOM_SPEC_SIZE = 4

private fun CustomSpec.toSaved(): List<String?> = listOf(label, value, group, subgroup)

private fun customSpec(saved: List<*>) =
    CustomSpec(label = saved[0] as String, value = saved[1] as String, group = saved[2] as String?, subgroup = saved[3] as String?)
