package com.fearmikey.garage.ui.vehicle

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.fearmikey.garage.R
import com.fearmikey.garage.data.local.entity.CustomSpecGroup
import com.fearmikey.garage.data.local.entity.VehicleSpecs
import com.fearmikey.garage.ui.components.DiscardChangesDialog
import com.fearmikey.garage.ui.components.DiscardGuardBackHandler
import com.fearmikey.garage.ui.components.discardGuardSheetProperties
import com.fearmikey.garage.ui.components.rememberDiscardGuardedSheetState
import com.fearmikey.garage.ui.components.verticalScrollbar
import com.fearmikey.garage.ui.util.UnitSystem

/** One editable standard spec field: how to read it from and write it into [VehicleSpecs]. */
internal data class EditableSpecField(
    @StringRes val labelRes: Int,
    val get: (VehicleSpecs) -> String?,
    val set: (VehicleSpecs, String) -> VehicleSpecs,
    val keyboardType: KeyboardType = KeyboardType.Text,
    val suffix: ((UnitSystem, Boolean) -> String)? = null,
)

private val weightSuffix: (UnitSystem, Boolean) -> String = { unitSystem, _ -> SpecUnits.weightUnit(unitSystem) }

/** The standard fields of each group, in the order the Specs tab shows them ([SpecSheet]). */
private val editableSpecFields: Map<String, List<EditableSpecField>> = mapOf(
    CustomSpecGroup.ENGINE to listOf(
        EditableSpecField(R.string.specs_cylinders, { it.engineCylinders }, { s, v -> s.copy(engineCylinders = v) }, KeyboardType.Number),
        EditableSpecField(R.string.specs_displacement, { it.displacementL }, { s, v -> s.copy(displacementL = v) }, KeyboardType.Decimal) { _, moto -> SpecUnits.displacementUnit(moto) },
        EditableSpecField(R.string.specs_horsepower, { it.engineHp }, { s, v -> s.copy(engineHp = v) }, KeyboardType.Decimal) { _, _ -> "hp" },
        EditableSpecField(R.string.specs_fuel_type, { it.fuelType }, { s, v -> s.copy(fuelType = v) }),
        EditableSpecField(R.string.specs_transmission, { it.transmissionStyle }, { s, v -> s.copy(transmissionStyle = v) }),
        EditableSpecField(R.string.specs_transmission_speeds, { it.transmissionSpeeds }, { s, v -> s.copy(transmissionSpeeds = v) }, KeyboardType.Number),
    ),
    CustomSpecGroup.WEIGHTS to listOf(
        EditableSpecField(R.string.specs_towing_braked, { it.trailerBrakedCapacity }, { s, v -> s.copy(trailerBrakedCapacity = v) }, suffix = weightSuffix),
        EditableSpecField(R.string.specs_towing_unbraked, { it.trailerUnbrakedCapacity }, { s, v -> s.copy(trailerUnbrakedCapacity = v) }, suffix = weightSuffix),
        EditableSpecField(R.string.specs_gcwr, { it.gcwr }, { s, v -> s.copy(gcwr = v) }, suffix = weightSuffix),
        EditableSpecField(R.string.specs_gvwr, { it.gvwr }, { s, v -> s.copy(gvwr = v) }, suffix = weightSuffix),
        EditableSpecField(R.string.specs_curb_weight, { it.curbWeight }, { s, v -> s.copy(curbWeight = v) }, suffix = weightSuffix),
    ),
    CustomSpecGroup.BODY to listOf(
        EditableSpecField(R.string.specs_vehicle_type, { it.vehicleType }, { s, v -> s.copy(vehicleType = v) }),
        EditableSpecField(R.string.specs_body_class, { it.bodyClass }, { s, v -> s.copy(bodyClass = v) }),
        EditableSpecField(R.string.specs_doors, { it.doors }, { s, v -> s.copy(doors = v) }, KeyboardType.Number),
        EditableSpecField(R.string.specs_series, { it.series }, { s, v -> s.copy(series = v) }),
    ),
    SpecLayout.MANUFACTURING to listOf(
        EditableSpecField(R.string.specs_manufacturer, { it.manufacturer }, { s, v -> s.copy(manufacturer = v) }),
        EditableSpecField(R.string.specs_plant_city, { it.plantCity }, { s, v -> s.copy(plantCity = v) }),
        EditableSpecField(R.string.specs_plant_state, { it.plantState }, { s, v -> s.copy(plantState = v) }),
        EditableSpecField(R.string.specs_plant_country, { it.plantCountry }, { s, v -> s.copy(plantCountry = v) }),
    ),
)

/** One entry of the editor's list. [key] is unique and stable, so fields keep their focus when rows move. */
internal sealed interface EditorItem {
    val key: String

    data class GroupHeader(val group: String) : EditorItem {
        override val key get() = groupItemKey(group)
    }

    data class Field(val field: EditableSpecField) : EditorItem {
        override val key get() = "field:${field.labelRes}"
    }

    data class SubgroupHeader(val group: String, val subgroup: String) : EditorItem {
        override val key get() = subgroupItemKey(group, subgroup)
    }

    data class Spec(val row: SpecRow) : EditorItem {
        override val key get() = specItemKey(row.id)
    }

    /** "Add spec" for a group or subgroup, with the group's quick-add suggestions. */
    data class AddSpec(val group: String, val subgroup: String?) : EditorItem {
        override val key get() = "add:$group\n${subgroup.orEmpty()}"
    }
}

private fun groupItemKey(group: String) = "group:$group"
private fun subgroupItemKey(group: String, subgroup: String) = "subgroup:$group\n$subgroup"
private fun specItemKey(id: Long) = "spec:$id"

/** The editor's list: every group's header, and what is in the groups of [openGroups] (issue #176). */
internal fun editorItems(rows: List<SpecRow>, openGroups: Set<String>): List<EditorItem> {
    val sections = SpecRows.sections(rows).associateBy { it.group }
    return SpecLayout.groupOrder(rows.map { it.group }).flatMap { group ->
        val blocks = sections[group]?.blocks.orEmpty()
        buildList {
            add(EditorItem.GroupHeader(group))
            if (group !in openGroups) return@buildList
            editableSpecFields[group].orEmpty().forEach { add(EditorItem.Field(it)) }
            if (group == SpecLayout.MANUFACTURING) return@buildList
            blocks.filter { it.subgroup == null }.flatMap { it.rows }.forEach { add(EditorItem.Spec(it)) }
            add(EditorItem.AddSpec(group, null))
            for (block in blocks) {
                val subgroup = block.subgroup ?: continue
                add(EditorItem.SubgroupHeader(group, subgroup))
                block.rows.forEach { add(EditorItem.Spec(it)) }
                add(EditorItem.AddSpec(group, subgroup))
            }
        }
    }
}

/** How many specs of [group] have a value: its standard fields in [fields] and its custom [rows]. */
internal fun filledSpecCount(group: String, fields: VehicleSpecs, rows: List<SpecRow>): Int =
    editableSpecFields[group].orEmpty().count { !it.get(fields).isNullOrBlank() } +
        rows.count { it.group == group && it.spec.value.isNotBlank() }

/** The dialog open over the editor, if any. */
private sealed interface EditorDialog {
    data object AddGroup : EditorDialog
    data class MoveToNewGroup(val id: Long) : EditorDialog
    data class RenameGroup(val group: String) : EditorDialog
    data class DeleteGroup(val group: String) : EditorDialog
    data class AddSubgroup(val group: String) : EditorDialog
    data class RenameSubgroup(val group: String, val subgroup: String) : EditorDialog
    data class DeleteSubgroup(val group: String, val subgroup: String) : EditorDialog
    data class Move(val row: SpecRow) : EditorDialog
    data object Discard : EditorDialog
}

@Composable
private fun specGroupTitle(group: String): String =
    CustomSpecGroup.customName(group) ?: stringResource(SpecSheet.titleRes(group))

/**
 * The Specs editor. It shows the Specs tab's groups in the tab's order, each with its standard fields and custom
 * rows, which can be reordered, moved between groups and put in groups and subgroups of the user's own (issue #168).
 * Every group starts closed and opens with a tap on its header (issue #176); which ones are open isn't stored.
 * What was typed survives a rotation and Android closing the app in the background ([vehicleSpecsSaver], [specRowsSaver]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditSpecsSheet(
    initial: VehicleSpecs,
    unitSystem: UnitSystem,
    isMotorcycle: Boolean,
    isElectric: Boolean,
    onDismiss: () -> Unit,
    onSave: (VehicleSpecs) -> Unit,
) {
    val translations = rememberPresetTranslations()
    // Saved with the edits: when Android restores the editor, [initial] can still be empty because the specs aren't loaded yet.
    val opened = rememberSaveable(saver = vehicleSpecsSaver) { initial }
    val openedFields = remember(opened, isMotorcycle) {
        opened.copy(displacementL = SpecUnits.displacementForInput(opened.displacementL, isMotorcycle).ifEmpty { null })
    }
    val openedRows = remember(opened, translations) { SpecRows.open(opened.customSpecs, SpecPresets.groupByLabel(translations)) }
    var fields by rememberSaveable(stateSaver = vehicleSpecsSaver) { mutableStateOf(openedFields) }
    var rows by rememberSaveable(stateSaver = specRowsSaver) { mutableStateOf(openedRows) }
    var dialog by remember { mutableStateOf<EditorDialog?>(null) }
    var scrollToKey by remember { mutableStateOf<String?>(null) }
    var showSuggestions by rememberSaveable { mutableStateOf(SpecPresets.expandedByDefault(isMotorcycle, isElectric)) }

    var openGroups by rememberSaveable { mutableStateOf(emptySet<String>()) }

    val items = remember(rows, openGroups) { editorItems(rows, openGroups) }
    val listState = rememberLazyListState()
    val drag = rememberSpecDragState(listState, block = { SpecRows.block(rows, it) }) { id, target -> rows = SpecRows.reorder(rows, id, target) }
    // A field typed in and cleared again counts as unchanged.
    val isDirty = rows != openedRows || VehicleSpecsViewModel.normalize(fields) != VehicleSpecsViewModel.normalize(openedFields)

    LaunchedEffect(scrollToKey) {
        val index = items.indexOfFirst { it.key == scrollToKey }
        if (index >= 0) listState.animateScrollToItem(index + HEADER_ITEMS)
        scrollToKey = null
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberDiscardGuardedSheetState({ isDirty }) { dialog = EditorDialog.Discard },
        properties = discardGuardSheetProperties(isDirty),
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        DiscardGuardBackHandler(isDirty) { dialog = EditorDialog.Discard }
        Column(modifier = Modifier.navigationBarsPadding().imePadding()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f, fill = false).verticalScrollbar(listState),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "intro") {
                    EditorIntro(showSuggestions, onToggleSuggestions = { showSuggestions = !showSuggestions })
                }
                items(items, key = { it.key }, contentType = { it::class }) { item ->
                    when (item) {
                        is EditorItem.GroupHeader -> GroupHeader(
                            group = item.group,
                            isOpen = item.group in openGroups,
                            filledCount = filledSpecCount(item.group, fields, rows),
                            onToggle = {
                                // A row being dragged with another finger leaves the list when its group closes.
                                drag.stop()
                                openGroups = if (item.group in openGroups) openGroups - item.group else openGroups + item.group
                            },
                            onDialog = { dialog = it },
                        )
                        is EditorItem.Field -> StandardField(item.field, fields, unitSystem, isMotorcycle) { fields = it }
                        is EditorItem.SubgroupHeader -> SubgroupHeader(item.group, item.subgroup, onDialog = { dialog = it })
                        is EditorItem.Spec -> {
                            val id = item.row.id
                            val dragging = drag.draggedId == id
                            val block = SpecRows.block(rows, id)
                            CustomSpecRow(
                                row = item.row,
                                dragging = dragging,
                                handleModifier = Modifier.pointerInput(id) {
                                    detectVerticalDragGestures(
                                        onDragStart = { drag.start(id) },
                                        onDragEnd = drag::stop,
                                        onDragCancel = drag::stop,
                                    ) { change, amount ->
                                        change.consume()
                                        drag.dragBy(amount)
                                    }
                                },
                                onMoveUp = { rows = SpecRows.step(rows, id, -1) }.takeIf { block.first() != id },
                                onMoveDown = { rows = SpecRows.step(rows, id, 1) }.takeIf { block.last() != id },
                                onMoveToGroup = { dialog = EditorDialog.Move(item.row) },
                                onLabelChange = { rows = SpecRows.setLabel(rows, id, it) },
                                onValueChange = { rows = SpecRows.setValue(rows, id, it) },
                                onRemove = { rows = SpecRows.remove(rows, id) },
                                modifier = if (dragging) {
                                    Modifier.zIndex(1f).graphicsLayer { translationY = drag.translationOf(id) }
                                } else {
                                    Modifier.animateItem()
                                },
                            )
                        }
                        is EditorItem.AddSpec -> AddSpec(
                            suggestions = if (showSuggestions && item.subgroup == null) {
                                presetSuggestions(item.group, rows, translations)
                            } else {
                                emptyList()
                            },
                            onAdd = { rows = SpecRows.add(rows, item.group, item.subgroup, it) },
                        )
                    }
                }
                item(key = "add-group") {
                    OutlinedButton(onClick = { dialog = EditorDialog.AddGroup }) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Text(stringResource(R.string.spec_group_add), modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = { if (isDirty) dialog = EditorDialog.Discard else onDismiss() }) { Text(stringResource(R.string.specs_cancel)) }
                Button(
                    onClick = {
                        onSave(
                            fields.copy(
                                displacementL = fields.displacementL?.let { SpecUnits.displacementFromInput(it, isMotorcycle) },
                                customSpecs = SpecRows.save(rows, openedRows, opened.customSpecs),
                            ),
                        )
                    },
                ) { Text(stringResource(R.string.specs_save)) }
            }
        }
    }

    EditorDialogs(
        dialog = dialog,
        rows = rows,
        openGroups = openGroups,
        onDialog = { dialog = it },
        onRows = { changed, open, scrollTo ->
            rows = changed
            openGroups = open
            scrollToKey = scrollTo
            dialog = null
        },
        onDiscard = onDismiss,
    )
}

/** List items above [editorItems]: the title block. */
private const val HEADER_ITEMS = 1

@Composable
private fun EditorIntro(showSuggestions: Boolean, onToggleSuggestions: () -> Unit) {
    Column {
        Text(
            stringResource(R.string.specs_edit_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            stringResource(R.string.specs_edit_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.spec_presets_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onToggleSuggestions) {
                Text(stringResource(if (showSuggestions) R.string.spec_presets_hide else R.string.spec_presets_show))
            }
        }
        if (showSuggestions) {
            Text(
                stringResource(R.string.spec_presets_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A group's title and how much of it is filled in. A tap opens or closes the group. */
@Composable
private fun GroupHeader(
    group: String,
    isOpen: Boolean,
    filledCount: Int,
    onToggle: () -> Unit,
    onDialog: (EditorDialog) -> Unit,
) {
    val title = specGroupTitle(group)
    val toggleLabel = stringResource(if (isOpen) R.string.cost_collapse else R.string.cost_expand)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .clickable(onClickLabel = toggleLabel, role = Role.Button, onClick = onToggle)
                // TalkBack says "expanded" or "collapsed" from these.
                .semantics {
                    if (isOpen) collapse { onToggle(); true } else expand { onToggle(); true }
                }
                .heightIn(min = 48.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    pluralStringResource(R.plurals.spec_group_filled, filledCount, filledCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                if (isOpen) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (group != SpecLayout.MANUFACTURING) {
            OverflowMenu(title) { close ->
                MenuItem(R.string.spec_subgroup_add) { close(); onDialog(EditorDialog.AddSubgroup(group)) }
                if (CustomSpecGroup.customName(group) != null) {
                    MenuItem(R.string.spec_group_rename) { close(); onDialog(EditorDialog.RenameGroup(group)) }
                    MenuItem(R.string.spec_group_delete) { close(); onDialog(EditorDialog.DeleteGroup(group)) }
                }
            }
        } else {
            // Keeps the arrows of all groups in one column.
            Spacer(modifier = Modifier.size(48.dp))
        }
    }
}

@Composable
private fun SubgroupHeader(group: String, subgroup: String, onDialog: (EditorDialog) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            subgroup,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        OverflowMenu(subgroup) { close ->
            MenuItem(R.string.spec_subgroup_rename) { close(); onDialog(EditorDialog.RenameSubgroup(group, subgroup)) }
            MenuItem(R.string.spec_subgroup_delete) { close(); onDialog(EditorDialog.DeleteSubgroup(group, subgroup)) }
        }
    }
}

/** A three-dot button described as "Options for [of]" and its menu. */
@Composable
private fun OverflowMenu(of: String, content: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.spec_options, of))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            content { open = false }
        }
    }
}

@Composable
private fun MenuItem(@StringRes text: Int, enabled: Boolean = true, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(text)) }, onClick = onClick, enabled = enabled)
}

@Composable
private fun StandardField(
    field: EditableSpecField,
    specs: VehicleSpecs,
    unitSystem: UnitSystem,
    isMotorcycle: Boolean,
    onChange: (VehicleSpecs) -> Unit,
) {
    val text = field.get(specs).orEmpty()
    // Only label bare numbers; text that carries its own unit (e.g. "4480 lbs") stays as is.
    val suffixText = field.suffix?.takeIf { text.isBlank() || SpecUnits.isBareNumber(text) }?.invoke(unitSystem, isMotorcycle)
    OutlinedTextField(
        value = text,
        onValueChange = { onChange(field.set(specs, it)) },
        label = { Text(stringResource(field.labelRes)) },
        suffix = suffixText?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = field.keyboardType),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun CustomSpecRow(
    row: SpecRow,
    dragging: Boolean,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?,
    onMoveToGroup: () -> Unit,
    onLabelChange: (String) -> Unit,
    onValueChange: (String) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    handleModifier: Modifier = Modifier,
) {
    val name = row.spec.label.ifBlank { stringResource(R.string.specs_custom_label) }
    val moveUp = stringResource(R.string.spec_move_up)
    val moveDown = stringResource(R.string.spec_move_down)
    Surface(
        color = if (dragging) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        shadowElevation = if (dragging) 6.dp else 0.dp,
        modifier = modifier,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = handleModifier
                    .size(48.dp)
                    .semantics {
                        // Dragging needs sight; TalkBack offers the same as actions (and in the row's menu).
                        customActions = listOfNotNull(
                            onMoveUp?.let { CustomAccessibilityAction(moveUp) { it(); true } },
                            onMoveDown?.let { CustomAccessibilityAction(moveDown) { it(); true } },
                        )
                    },
            ) {
                Icon(
                    Icons.Filled.DragHandle,
                    contentDescription = stringResource(R.string.spec_reorder, name),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                OutlinedTextField(
                    value = row.spec.label,
                    onValueChange = onLabelChange,
                    label = { Text(stringResource(R.string.specs_custom_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = row.spec.value,
                    onValueChange = onValueChange,
                    label = { Text(stringResource(R.string.specs_custom_value)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            OverflowMenu(name) { close ->
                MenuItem(R.string.spec_move_up, enabled = onMoveUp != null) { close(); onMoveUp?.invoke() }
                MenuItem(R.string.spec_move_down, enabled = onMoveDown != null) { close(); onMoveDown?.invoke() }
                MenuItem(R.string.spec_move_to_group) { close(); onMoveToGroup() }
                MenuItem(R.string.specs_remove_custom) { close(); onRemove() }
            }
        }
    }
}

/**
 * Labels of [group]'s quick-add presets (issue #116: e-scooter, e-bike and motorcycle details the standard fields
 * don't cover) that aren't among [rows] yet, in any app language.
 */
@Composable
private fun presetSuggestions(group: String, rows: List<SpecRow>, translations: Map<Int, Set<String>>): List<String> {
    val presets = SpecPresets.groups.filter { it.groupKey == group }.flatMap { it.labelRes }
        .map { SpecPresets.Preset(stringResource(it), translations[it].orEmpty()) }
    return SpecPresets.missingPresets(presets, rows.map { it.spec })
}

@Composable
private fun AddSpec(suggestions: List<String>, onAdd: (label: String) -> Unit) {
    Column {
        TextButton(onClick = { onAdd("") }) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Text(stringResource(R.string.specs_add_custom), modifier = Modifier.padding(start = 8.dp))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            suggestions.forEach { label ->
                val addDescription = stringResource(R.string.spec_preset_add, label)
                AssistChip(
                    onClick = { onAdd(label) },
                    label = { Text(label) },
                    leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
                    modifier = Modifier.semantics { contentDescription = addDescription },
                )
            }
        }
    }
}

@Composable
private fun EditorDialogs(
    dialog: EditorDialog?,
    rows: List<SpecRow>,
    openGroups: Set<String>,
    onDialog: (EditorDialog?) -> Unit,
    onRows: (rows: List<SpecRow>, openGroups: Set<String>, scrollToKey: String?) -> Unit,
    onDiscard: () -> Unit,
) {
    val close = { onDialog(null) }
    when (dialog) {
        null -> Unit
        EditorDialog.AddGroup -> NameDialog(R.string.spec_group_add, taken = SpecRows.groupNames(rows), hint = R.string.spec_group_empty_hint, onDismiss = close) {
            val group = CustomSpecGroup.custom(it)
            onRows(SpecRows.add(rows, group), openGroups + group, groupItemKey(group))
        }
        is EditorDialog.MoveToNewGroup -> NameDialog(R.string.spec_group_add, taken = SpecRows.groupNames(rows), onDismiss = close) {
            val group = CustomSpecGroup.custom(it)
            onRows(SpecRows.moveTo(rows, dialog.id, group, null), openGroups + group, null)
        }
        is EditorDialog.RenameGroup -> NameDialog(
            R.string.spec_group_rename,
            taken = SpecRows.groupNames(rows),
            current = CustomSpecGroup.customName(dialog.group),
            onDismiss = close,
        ) {
            val open = if (dialog.group in openGroups) openGroups - dialog.group + CustomSpecGroup.custom(it) else openGroups
            onRows(SpecRows.renameGroup(rows, dialog.group, it), open, null)
        }
        is EditorDialog.AddSubgroup -> NameDialog(
            R.string.spec_subgroup_add,
            taken = SpecRows.subgroupNames(rows, dialog.group),
            hint = R.string.spec_group_empty_hint,
            onDismiss = close,
        ) { onRows(SpecRows.add(rows, dialog.group, it), openGroups + dialog.group, subgroupItemKey(dialog.group, it)) }
        is EditorDialog.RenameSubgroup -> NameDialog(
            R.string.spec_subgroup_rename,
            taken = SpecRows.subgroupNames(rows, dialog.group),
            current = dialog.subgroup,
            onDismiss = close,
        ) { onRows(SpecRows.renameSubgroup(rows, dialog.group, dialog.subgroup, it), openGroups, null) }
        is EditorDialog.DeleteGroup -> ConfirmDeleteDialog(
            title = R.string.spec_group_delete,
            message = stringResource(R.string.spec_group_delete_message, specGroupTitle(dialog.group)),
            onDismiss = close,
        ) { onRows(SpecRows.deleteGroup(rows, dialog.group), openGroups - dialog.group, null) }
        is EditorDialog.DeleteSubgroup -> ConfirmDeleteDialog(
            title = R.string.spec_subgroup_delete,
            message = stringResource(R.string.spec_subgroup_delete_message, dialog.subgroup),
            onDismiss = close,
        ) { onRows(SpecRows.deleteSubgroup(rows, dialog.group, dialog.subgroup), openGroups, null) }
        is EditorDialog.Move -> MoveDialog(
            row = dialog.row,
            rows = rows,
            onDismiss = close,
            onNewGroup = { onDialog(EditorDialog.MoveToNewGroup(dialog.row.id)) },
        ) { group, subgroup -> onRows(SpecRows.moveTo(rows, dialog.row.id, group, subgroup), openGroups + group, null) }
        EditorDialog.Discard -> DiscardChangesDialog(onKeepEditing = close, onDiscard = onDiscard)
    }
}

/** Asks for a group or subgroup name that isn't among [taken]; [current] is the name being changed. */
@Composable
private fun NameDialog(
    @StringRes title: Int,
    taken: List<String>,
    current: String? = null,
    @StringRes hint: Int? = null,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(current.orEmpty()) }
    val isTaken = SpecRows.isTaken(name, taken, current)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(MAX_NAME_LENGTH) },
                label = { Text(stringResource(R.string.specs_custom_label)) },
                singleLine = true,
                isError = isTaken,
                supportingText = (if (isTaken) R.string.spec_name_taken else hint)?.let { { Text(stringResource(it)) } },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank() && !isTaken) { Text(stringResource(R.string.common_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

private const val MAX_NAME_LENGTH = 60

@Composable
private fun ConfirmDeleteDialog(@StringRes title: Int, message: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.common_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** Every group and subgroup a row can go to, plus "New group". */
@Composable
private fun MoveDialog(
    row: SpecRow,
    rows: List<SpecRow>,
    onDismiss: () -> Unit,
    onNewGroup: () -> Unit,
    onMove: (group: String, subgroup: String?) -> Unit,
) {
    val targets = (SpecLayout.groupOrder(rows.map { it.group }) - SpecLayout.MANUFACTURING)
        .flatMap { group -> listOf<Pair<String, String?>>(group to null) + SpecRows.subgroupNames(rows, group).map { group to it } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.spec_move_to_group)) },
        text = {
            Column {
                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    items(targets) { (group, subgroup) ->
                        val selected = row.group == group && row.subgroup == subgroup
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(selected = selected, role = Role.RadioButton) { onMove(group, subgroup) }
                                .padding(start = if (subgroup == null) 0.dp else 24.dp, top = 12.dp, bottom = 12.dp),
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Text(subgroup ?: specGroupTitle(group), modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
                // Outside the list, so it stays in sight when there are many groups.
                TextButton(onClick = onNewGroup) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text(stringResource(R.string.spec_group_new), modifier = Modifier.padding(start = 8.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/**
 * Drag and drop of the custom rows inside their block. The dragged row follows the finger while its place in the list
 * changes under it, one neighbor at a time; near the top or bottom edge the list scrolls along.
 */
private class SpecDragState(
    private val list: LazyListState,
    private val block: (Long) -> List<Long>,
    private val onReorder: (id: Long, target: Long) -> Unit,
) {
    var draggedId by mutableStateOf<Long?>(null)
        private set

    /** Where the dragged row's top is on screen, in the list's coordinates. */
    private var top by mutableFloatStateOf(0f)

    private fun info(id: Long): LazyListItemInfo? = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == specItemKey(id) }

    fun start(id: Long) {
        top = info(id)?.offset?.toFloat() ?: return
        draggedId = id
    }

    fun dragBy(amount: Float) {
        top += amount
    }

    fun stop() {
        draggedId = null
    }

    fun translationOf(id: Long): Float = info(id)?.let { top - it.offset } ?: 0f

    /**
     * Runs once per frame while dragging, so it never works with positions from before the last reorder. Scrolls by up to
     * [maxScroll], less the farther the row is from the edge of the list.
     */
    suspend fun step(edge: Float, maxScroll: Float) {
        val id = draggedId ?: return
        val dragged = info(id) ?: return
        val order = block(id)
        val at = order.indexOf(id)
        val previous = order.getOrNull(at - 1)
        val next = order.getOrNull(at + 1)
        val bottom = top + dragged.size

        val target = previous?.takeIf { p -> info(p)?.let { top < it.offset + it.size / 2f } == true }
            ?: next?.takeIf { n -> info(n)?.let { bottom > it.offset + it.size / 2f } == true }
        if (target != null) {
            // The list keeps its first visible row in place; when that row takes part in the swap, keep the position instead.
            if (list.firstVisibleItemIndex in listOf(dragged.index, info(target)?.index)) {
                list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
            }
            onReorder(id, target)
            return
        }

        val above = list.layoutInfo.viewportStartOffset + edge - top
        val below = bottom - (list.layoutInfo.viewportEndOffset - edge)
        when {
            above > 0 && previous != null -> list.scrollBy(-minOf(above / edge, 1f) * maxScroll)
            below > 0 && next != null -> list.scrollBy(minOf(below / edge, 1f) * maxScroll)
        }
    }
}

@Composable
private fun rememberSpecDragState(
    list: LazyListState,
    block: (Long) -> List<Long>,
    onReorder: (id: Long, target: Long) -> Unit,
): SpecDragState {
    val currentBlock by rememberUpdatedState(block)
    val currentOnReorder by rememberUpdatedState(onReorder)
    val state = remember(list) { SpecDragState(list, { currentBlock(it) }, { id, target -> currentOnReorder(id, target) }) }
    val density = LocalDensity.current
    LaunchedEffect(state.draggedId) {
        var last = withFrameNanos { it }
        while (state.draggedId != null) {
            val now = withFrameNanos { it }
            // Time-based, so the list scrolls equally fast on 60 and 120 Hz screens and doesn't leap after a slow frame.
            val seconds = ((now - last) / 1e9f).coerceAtMost(0.05f)
            last = now
            with(density) { state.step(edge = 56.dp.toPx(), maxScroll = 700.dp.toPx() * seconds) }
        }
    }
    return state
}
