package com.fearmikey.garage.ui.fuel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.fearmikey.garage.R
import com.fearmikey.garage.data.fuel.VoltageEstimate
import com.fearmikey.garage.data.fuel.VoltagePosition
import com.fearmikey.garage.data.fuel.VoltageRowError
import com.fearmikey.garage.data.fuel.VoltageRowInput
import com.fearmikey.garage.data.fuel.VoltageTable
import com.fearmikey.garage.data.local.entity.VoltagePoint
import com.fearmikey.garage.ui.components.DiscardChangesDialog

private fun String.voltageInput(): String = filter { it.isDigit() || it == '.' || it == ',' }

/**
 * "From voltage" in the charging form (issue #168): estimates the battery % from the vehicle's voltage
 * [table] and hands it to [onUse]. Without a usable table it opens the table editor first. Runs on top of the
 * charging form, which keeps everything typed so far.
 *
 * @param fieldLabel the form field the % goes to.
 */
@Composable
internal fun VoltagePercentDialog(
    fieldLabel: String,
    table: List<VoltagePoint>,
    onSaveTable: (List<VoltagePoint>) -> Unit,
    onUse: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    // The saved table comes back through the database a moment later; calculate with it right away.
    var current by remember(table) { mutableStateOf(table) }
    val usable = VoltageTable.usable(current)
    var editingTable by remember { mutableStateOf(usable == null) }
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }

    if (editingTable) {
        VoltageTableDialog(
            table = current,
            onSave = { saved ->
                onSaveTable(saved)
                current = saved
                editingTable = false
                if (saved.isEmpty()) onDismiss()
            },
            onDismiss = { if (usable == null) onDismiss() else editingTable = false },
        )
        return
    }

    val firstVolts = VoltageTable.parseVolts(first)
    val secondVolts = VoltageTable.parseVolts(second)
    val firstInvalid = first.isNotBlank() && firstVolts == null
    val secondInvalid = second.isNotBlank() && secondVolts == null
    val estimate = firstVolts?.takeIf { !secondInvalid }?.let { VoltageTable.estimate(current, it, secondVolts) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.voltage_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(fieldLabel, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.voltage_dialog_hint))
                VoltageField(first, { first = it }, stringResource(R.string.voltage_reading), firstInvalid, ImeAction.Next)
                VoltageField(second, { second = it }, stringResource(R.string.voltage_reading_second), secondInvalid, ImeAction.Done)
                VoltageResult(estimate, averaged = secondVolts != null)
                TextButton(onClick = { editingTable = true }) { Text(stringResource(R.string.voltage_table_edit)) }
            }
        },
        confirmButton = {
            TextButton(onClick = { estimate?.let { onUse(it.percent) } }, enabled = estimate != null) {
                Text(stringResource(R.string.voltage_use))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun VoltageField(value: String, onValueChange: (String) -> Unit, label: String, invalid: Boolean, imeAction: ImeAction) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.voltageInput()) },
        label = { Text(label) },
        singleLine = true,
        isError = invalid,
        supportingText = if (invalid) {
            { Text(stringResource(R.string.voltage_error_volts)) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = imeAction),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun VoltageResult(estimate: VoltageEstimate?, averaged: Boolean) {
    if (estimate == null) return
    val locale = LocalConfiguration.current.locales[0]
    Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
        Text(stringResource(R.string.voltage_result, estimate.percent), style = MaterialTheme.typography.titleMedium)
        if (averaged) {
            Text(
                stringResource(R.string.voltage_result_average, String.format(locale, "%.2f", estimate.volts)),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        when (estimate.position) {
            VoltagePosition.BELOW -> Text(stringResource(R.string.voltage_result_below), style = MaterialTheme.typography.bodySmall)
            VoltagePosition.ABOVE -> Text(stringResource(R.string.voltage_result_above), style = MaterialTheme.typography.bodySmall)
            VoltagePosition.INSIDE -> Unit
        }
    }
}

/**
 * Editor for a vehicle's voltage table. Rows can be typed in any order; [onSave] gets them lowest voltage
 * first. Saving with every row removed deletes the table.
 */
@Composable
internal fun VoltageTableDialog(
    table: List<VoltagePoint>,
    onSave: (List<VoltagePoint>) -> Unit,
    onDismiss: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val opened = remember {
        table.map { VoltageRowInput(VoltageTable.formatVolts(it.volts, locale), it.percent.toString()) }
            .ifEmpty { List(VoltageTable.MIN_ROWS) { VoltageRowInput() } }
    }
    var rows by remember { mutableStateOf(opened) }
    var showErrors by remember { mutableStateOf(false) }
    var showDiscard by remember { mutableStateOf(false) }
    val check = VoltageTable.check(rows)
    // Nothing filled in is only worth saving when it removes a table.
    val tooFewRows = check.tooFewRows || (table.isEmpty() && rows.all { it.isBlank })
    val dirty = rows.filterNot { it.isBlank } != opened.filterNot { it.isBlank }
    val close = { if (dirty) showDiscard = true else onDismiss() }

    if (showDiscard) {
        DiscardChangesDialog(onKeepEditing = { showDiscard = false }, onDiscard = onDismiss)
    }

    AlertDialog(
        onDismissRequest = close,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.voltage_table_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.voltage_table_hint))
                rows.forEachIndexed { index, row ->
                    VoltageTableRow(
                        number = index + 1,
                        row = row,
                        error = check.errors[index].takeIf { showErrors },
                        onChange = { changed -> rows = rows.toMutableList().also { it[index] = changed } },
                        onDelete = { rows = rows.filterIndexed { i, _ -> i != index } },
                    )
                }
                if (showErrors && tooFewRows) {
                    Text(stringResource(R.string.voltage_error_too_few), color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = { rows = rows + VoltageRowInput() }) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text(stringResource(R.string.voltage_table_add_row))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (check.isValid && !tooFewRows) onSave(check.points) else showErrors = true },
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun VoltageTableRow(
    number: Int,
    row: VoltageRowInput,
    error: VoltageRowError?,
    onChange: (VoltageRowInput) -> Unit,
    onDelete: () -> Unit,
) {
    val voltsError = error == VoltageRowError.VOLTS_INVALID || error == VoltageRowError.VOLTS_DUPLICATE
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = row.volts,
                onValueChange = { onChange(row.copy(volts = it.voltageInput())) },
                label = { Text(stringResource(R.string.voltage_table_volts)) },
                singleLine = true,
                isError = voltsError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = row.percent,
                onValueChange = { onChange(row.copy(percent = it.filter(Char::isDigit))) },
                label = { Text(stringResource(R.string.voltage_table_percent)) },
                singleLine = true,
                isError = error != null && !voltsError,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.voltage_table_delete_row, number))
            }
        }
        if (error != null) {
            Text(
                stringResource(
                    when (error) {
                        VoltageRowError.VOLTS_INVALID -> R.string.voltage_error_volts
                        VoltageRowError.PERCENT_INVALID -> R.string.voltage_error_percent
                        VoltageRowError.VOLTS_DUPLICATE -> R.string.voltage_error_duplicate
                        VoltageRowError.PERCENT_NOT_RISING -> R.string.voltage_error_not_rising
                    },
                ),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
