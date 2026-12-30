package com.fearmikey.garage.ui.vehicle

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.fearmikey.garage.R
import com.fearmikey.garage.data.local.entity.TankFuel
import com.fearmikey.garage.ui.util.labelRes
import com.fearmikey.garage.ui.util.tankFuelLabel

/** "Second fuel tank" switch of the vehicle form, with a fuel per tank while it's on (discussion #185). */
@Composable
internal fun SecondTankSection(
    uiState: AddEditVehicleUiState,
    onSecondTankChanged: (Boolean) -> Unit,
    onTank1FuelChanged: (String) -> Unit,
    onTank2FuelChanged: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = uiState.hasSecondTank, role = Role.Switch, onValueChange = onSecondTankChanged),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(stringResource(R.string.vehicle_second_tank), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.vehicle_second_tank_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = uiState.hasSecondTank, onCheckedChange = null)
    }
    if (uiState.hasSecondTank) {
        TankFuelField(stringResource(R.string.vehicle_tank1_fuel), uiState.tank1Fuel, onTank1FuelChanged)
        TankFuelField(stringResource(R.string.vehicle_tank2_fuel), uiState.tank2Fuel, onTank2FuelChanged)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TankFuelField(label: String, stored: String, onChange: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = tankFuelLabel(stored),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            TankFuel.entries.forEach { fuel ->
                DropdownMenuItem(
                    text = { Text(stringResource(fuel.labelRes)) },
                    onClick = {
                        onChange(fuel.name)
                        expanded = false
                    },
                )
            }
        }
    }
}
