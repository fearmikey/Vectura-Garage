package com.fearmikey.garage.ui.maintenance

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TireRepair
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fearmikey.garage.R
import com.fearmikey.garage.data.local.entity.MaintenanceRecord
import com.fearmikey.garage.data.local.entity.VehiclePartsInfo
import com.fearmikey.garage.data.repository.VehicleRepository
import com.fearmikey.garage.ui.navigation.Destinations
import com.fearmikey.garage.ui.util.UnitConverter
import com.fearmikey.garage.ui.util.UnitSystem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** The vehicle's Parts tab, whose tire pressures are shown as the target while logging a check (discussion #188). */
@HiltViewModel
class TirePressureTargetsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    vehicleRepository: VehicleRepository,
) : ViewModel() {
    val parts: StateFlow<VehiclePartsInfo?> =
        (savedStateHandle.get<Long>(Destinations.VEHICLE_ID_ARG)?.let(vehicleRepository::getVehicleParts) ?: flowOf(null))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/**
 * The pressure to store for a form field. The [stored] text stays as it is when the field wasn't on
 * screen (another task is chosen) or still shows what it [opened] with, so saving in other units
 * never rounds it and changing the task never deletes it.
 */
internal fun tirePressureToStore(input: String, opened: String, stored: String, shown: Boolean, unitSystem: UnitSystem): String =
    if (!shown || input == opened) stored else UnitConverter.tirePressureFromInput(input, unitSystem).orEmpty()

/** "Front 35 PSI · Rear 38 PSI" in the user's unit, or null when nothing was measured. */
internal fun MaintenanceRecord.tirePressureSummary(resources: Resources, unitSystem: UnitSystem): String? =
    listOfNotNull(
        UnitConverter.formatTirePressure(tirePressureFront, unitSystem)?.let { resources.getString(R.string.tire_pressure_front_value, it) },
        UnitConverter.formatTirePressure(tirePressureRear, unitSystem)?.let { resources.getString(R.string.tire_pressure_rear_value, it) },
    ).joinToString(" · ").takeIf { it.isNotEmpty() }

/** The two optional readings in the log form, with the Parts tab's pressures as targets. */
@Composable
internal fun TirePressureFields(
    front: String,
    rear: String,
    onFrontChange: (String) -> Unit,
    onRearChange: (String) -> Unit,
    parts: VehiclePartsInfo?,
    unitSystem: UnitSystem,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PressureField(front, onFrontChange, stringResource(R.string.tire_pressure_front_label), parts?.tirePsiFront, unitSystem, Modifier.weight(1f))
        PressureField(rear, onRearChange, stringResource(R.string.tire_pressure_rear_label), parts?.tirePsiRear, unitSystem, Modifier.weight(1f))
    }
}

@Composable
private fun PressureField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    target: String?,
    unitSystem: UnitSystem,
    modifier: Modifier,
) {
    val formattedTarget = UnitConverter.formatTirePressure(target, unitSystem)
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        suffix = { Text(UnitConverter.tirePressureUnit(unitSystem)) },
        supportingText = formattedTarget?.let { { Text(stringResource(R.string.tire_pressure_target, it)) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
        modifier = modifier,
    )
}

/** The measured pressures under the date line of a Timeline row. */
@Composable
internal fun TirePressureLine(record: MaintenanceRecord, unitSystem: UnitSystem) {
    val summary = record.tirePressureSummary(LocalResources.current, unitSystem) ?: return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        Icon(
            Icons.Outlined.TireRepair,
            contentDescription = stringResource(R.string.tire_pressure_label),
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
