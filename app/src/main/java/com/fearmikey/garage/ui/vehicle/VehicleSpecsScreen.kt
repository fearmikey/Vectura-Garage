package com.fearmikey.garage.ui.vehicle

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fearmikey.garage.ui.components.editOnly
import com.fearmikey.garage.R
import com.fearmikey.garage.data.local.entity.VehicleSpecs
import com.fearmikey.garage.ui.components.EmptyState
import com.fearmikey.garage.ui.components.FabListBottomPadding
import com.fearmikey.garage.ui.components.verticalScrollbar
import com.fearmikey.garage.ui.theme.GarageTheme
import com.fearmikey.garage.ui.util.SampleData
import com.fearmikey.garage.ui.util.UnitSystem

@Composable
fun VehicleSpecsScreen(
    viewModel: VehicleSpecsViewModel = hiltViewModel(),
) {
    val specs by viewModel.specs.collectAsStateWithLifecycle()
    val unitSystem by viewModel.unitSystem.collectAsStateWithLifecycle()
    val isMotorcycle by viewModel.isMotorcycle.collectAsStateWithLifecycle()
    val isElectric by viewModel.isElectric.collectAsStateWithLifecycle()
    var showEditor by rememberSaveable { mutableStateOf(false) }

    VehicleSpecsContent(
        specs = specs,
        unitSystem = unitSystem,
        isMotorcycle = isMotorcycle,
        onEditClicked = { showEditor = true },
    )

    if (showEditor) {
        EditSpecsSheet(
            initial = specs ?: VehicleSpecs(vehicleId = viewModel.vehicleId),
            unitSystem = unitSystem,
            isMotorcycle = isMotorcycle,
            isElectric = isElectric,
            onDismiss = { showEditor = false },
            onSave = {
                viewModel.saveSpecs(it)
                showEditor = false
            },
        )
    }
}

/** Every preset label in every app language; see [SpecPresets.translations]. */
@Composable
internal fun rememberPresetTranslations(): Map<Int, Set<String>> {
    val context = LocalContext.current
    return remember(context) { SpecPresets.translations(context) }
}

@Composable
private fun VehicleSpecsContent(
    specs: VehicleSpecs?,
    unitSystem: UnitSystem = UnitSystem.IMPERIAL,
    isMotorcycle: Boolean = false,
    onEditClicked: () -> Unit = {},
) {
    val resources = LocalResources.current
    val translations = rememberPresetTranslations()
    val groups = remember(specs, unitSystem, isMotorcycle, resources, translations) {
        specs?.takeUnless { it.isEmpty() }
            ?.let { SpecSheet.groups(it, unitSystem, isMotorcycle, SpecPresets.groupByLabel(translations), resources::getString) }
            .orEmpty()
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = editOnly {
            FloatingActionButton(onClick = onEditClicked) {
                Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.specs_edit))
            }
        },
    ) { innerPadding ->
        if (groups.isEmpty()) {
            EmptyState(
                message = stringResource(R.string.specs_empty_message),
                modifier = Modifier.padding(innerPadding),
            )
        } else {
            val listState = rememberLazyListState()
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .padding(innerPadding)
                    .verticalScrollbar(listState),
                contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = FabListBottomPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(groups, key = { it.key }) { group ->
                    SpecGroupCard(group)
                }
            }
        }
    }
}

@Composable
private fun SpecGroupCard(group: SpecSheetGroup) {
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                group.title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            group.blocks.forEach { block ->
                if (block.subgroup != null) {
                    Text(
                        block.subgroup,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                    )
                }
                block.rows.forEach { (label, value) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (value.isNotBlank()) {
                                    clipboardManager.setText(AnnotatedString(value))
                                }
                            }
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            value,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.End,
                        )
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun VehicleSpecsScreenPreview() {
    GarageTheme {
        VehicleSpecsContent(specs = SampleData.tacomaSpecs)
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
private fun VehicleSpecsScreenEmptyPreview() {
    GarageTheme {
        VehicleSpecsContent(specs = null)
    }
}
