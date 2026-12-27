package com.fearmikey.garage.ui.vehicle

import androidx.annotation.StringRes
import com.fearmikey.garage.R
import com.fearmikey.garage.data.local.entity.CustomSpecGroup
import com.fearmikey.garage.data.local.entity.VehicleSpecs
import com.fearmikey.garage.ui.util.UnitSystem

/** One titled group of the vehicle's specs. [key] is unique; a user-made group may repeat a fixed group's title. */
data class SpecSheetGroup(val key: String, val title: String, val blocks: List<SpecSheetBlock>)

/** Label and value rows under an optional subgroup name. */
data class SpecSheetBlock(val subgroup: String?, val rows: List<Pair<String, String>>)

/** The vehicle's filled-in specs as they are shown to the user: standard fields first, then the custom rows. */
object SpecSheet {

    /** Title resource of a fixed group (or [SpecLayout.MANUFACTURING]); anything else is "Other specs". */
    @StringRes
    fun titleRes(group: String): Int = when (group) {
        CustomSpecGroup.ENGINE -> R.string.specs_group_engine
        CustomSpecGroup.WHEELS -> R.string.spec_preset_group_wheels
        CustomSpecGroup.BATTERY -> R.string.spec_preset_group_battery
        CustomSpecGroup.ELECTRICAL -> R.string.spec_group_electrical
        CustomSpecGroup.WEIGHTS -> R.string.specs_group_weights
        CustomSpecGroup.BODY -> R.string.specs_group_body
        SpecLayout.MANUFACTURING -> R.string.specs_group_manufacturing
        else -> R.string.specs_group_custom
    }

    /** [groupByLabel] is [SpecPresets.groupByLabel]; [str] reads a string resource in the app's language. */
    fun groups(
        specs: VehicleSpecs,
        unitSystem: UnitSystem,
        isMotorcycle: Boolean,
        groupByLabel: Map<String, String>,
        str: (Int) -> String,
    ): List<SpecSheetGroup> {
        val custom = SpecLayout.sections(
            specs.customSpecs.filter { it.label.isNotBlank() || it.value.isNotBlank() },
            { SpecPresets.effectiveGroup(it, groupByLabel) },
            { it.subgroup },
        ).associateBy { it.group }
        return SpecLayout.groupOrder(custom.keys.toList()).mapNotNull { group ->
            val blocks = custom[group]?.blocks.orEmpty().map { b -> SpecSheetBlock(b.subgroup, b.rows.map { it.label to it.value }) }
            val loose = standardRows(specs, group, unitSystem, isMotorcycle, str) + blocks.filter { it.subgroup == null }.flatMap { it.rows }
            val all = listOf(SpecSheetBlock(null, loose)).filter { it.rows.isNotEmpty() } + blocks.filter { it.subgroup != null }
            if (all.isEmpty()) null else SpecSheetGroup(group, CustomSpecGroup.customName(group) ?: str(titleRes(group)), all)
        }
    }

    private fun standardRows(
        specs: VehicleSpecs,
        group: String,
        unitSystem: UnitSystem,
        isMotorcycle: Boolean,
        str: (Int) -> String,
    ): List<Pair<String, String>> = with(specs) {
        fun formatWeight(value: String) = SpecUnits.formatWeight(value, unitSystem)
        val hasTowingOrWeightSpecs = listOf(trailerBrakedCapacity, trailerUnbrakedCapacity, gcwr, curbWeight)
            .any { !it.isNullOrBlank() }
        when (group) {
            CustomSpecGroup.ENGINE -> listOfNotNull(
                engineCylinders?.let { str(R.string.specs_cylinders) to it },
                displacementL?.let { str(R.string.specs_displacement) to SpecUnits.formatDisplacement(it, isMotorcycle) },
                engineHp?.let { str(R.string.specs_horsepower) to SpecUnits.withUnit(it, "hp") },
                fuelType?.let { str(R.string.specs_fuel_type) to it },
                transmissionStyle?.let { str(R.string.specs_transmission) to it },
                transmissionSpeeds?.let { str(R.string.specs_transmission_speeds) to it },
            )
            CustomSpecGroup.WEIGHTS -> if (hasTowingOrWeightSpecs) {
                listOfNotNull(
                    trailerBrakedCapacity?.let { str(R.string.specs_towing_braked) to formatWeight(it) },
                    trailerUnbrakedCapacity?.let { str(R.string.specs_towing_unbraked) to formatWeight(it) },
                    gcwr?.let { str(R.string.specs_gcwr) to formatWeight(it) },
                    gvwr?.let { str(R.string.specs_gvwr) to formatWeight(it) },
                    curbWeight?.let { str(R.string.specs_curb_weight) to formatWeight(it) },
                )
            } else {
                emptyList()
            }
            CustomSpecGroup.BODY -> listOfNotNull(
                vehicleType?.let { str(R.string.specs_vehicle_type) to it },
                bodyClass?.let { str(R.string.specs_body_class) to it },
                doors?.let { str(R.string.specs_doors) to it },
                series?.let { str(R.string.specs_series) to it },
                if (!hasTowingOrWeightSpecs) gvwr?.let { str(R.string.specs_gvwr) to formatWeight(it) } else null,
            )
            SpecLayout.MANUFACTURING -> listOfNotNull(
                manufacturer?.let { str(R.string.specs_manufacturer) to it },
                listOfNotNull(plantCity, plantState, plantCountry).joinToString(", ").takeIf { it.isNotBlank() }
                    ?.let { str(R.string.specs_plant) to it },
            )
            else -> emptyList()
        }
    }
}
