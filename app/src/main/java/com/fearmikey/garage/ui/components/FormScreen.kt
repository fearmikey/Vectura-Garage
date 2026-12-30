package com.fearmikey.garage.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fearmikey.garage.R
import kotlinx.coroutines.launch

/** Fields stop growing here, so a form on a tablet or in landscape stays readable. */
private const val FORM_MAX_WIDTH_DP = 640f

private const val FORM_SIDE_PADDING_DP = 16f

private const val LARGE_FONT_SCALE = 1.3f

private val FORM_LABEL_MIN_SIZE = 12.sp

/** Narrowest form (at font scale 1) where a date and a number still fit next to each other. */
private const val PAIR_MIN_WIDTH_DP = 320f

/**
 * Whether two short fields fit side by side in a window [windowWidthDp] wide. Larger text needs
 * more room, so the same phone stacks them at a large font size.
 */
internal fun formFieldsFitSideBySide(windowWidthDp: Float, fontScale: Float): Boolean {
    val formWidth = windowWidthDp.coerceAtMost(FORM_MAX_WIDTH_DP) - (2 * FORM_SIDE_PADDING_DP)
    return formWidth / fontScale.coerceAtLeast(1f) >= PAIR_MIN_WIDTH_DP
}

/**
 * A full-screen add/edit form (issue #189). Close and Save stay at the top while [content]
 * scrolls, so Save is on screen at any font size and with the keyboard open. Close and Back ask
 * before losing changes while [isDirty].
 *
 * Built on the bottom sheet's window, without the parts that make it a sheet (handle, rounded
 * corners, swipe to close), so callers show and hide it like the sheets it replaces.
 *
 * @param saveHint why Save is disabled, shown under the title.
 */
@Composable
fun FormScreen(
    title: String,
    isDirty: Boolean,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    saveEnabled: Boolean = true,
    saveLabel: String = stringResource(R.string.common_save),
    saveHint: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    FormScreenFrame(
        title = title,
        isDirty = isDirty,
        onDismiss = onDismiss,
        onSave = onSave,
        saveEnabled = saveEnabled,
        saveLabel = saveLabel,
        saveHint = saveHint,
    ) {
        val scrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollbar(scrollState)
                .verticalScroll(scrollState)
                .padding(start = FORM_SIDE_PADDING_DP.dp, end = FORM_SIDE_PADDING_DP.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

/** [FormScreen] for content that scrolls itself (a lazy list). No Save at the top while [onSave] is null. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormScreenFrame(
    title: String,
    isDirty: Boolean,
    onDismiss: () -> Unit,
    onSave: (() -> Unit)?,
    saveEnabled: Boolean = true,
    saveLabel: String = stringResource(R.string.common_save),
    saveHint: String? = null,
    body: @Composable () -> Unit,
) {
    var showDiscardDialog by remember { mutableStateOf(false) }
    val sheetState = rememberDiscardGuardedSheetState(isDirty = { isDirty }, onDismissBlocked = { showDiscardDialog = true })
    val scope = rememberCoroutineScope()

    if (showDiscardDialog) {
        DiscardChangesDialog(
            onKeepEditing = { showDiscardDialog = false },
            onDiscard = {
                showDiscardDialog = false
                onDismiss()
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = Dp.Unspecified,
        sheetGesturesEnabled = false,
        shape = RectangleShape,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        properties = discardGuardSheetProperties(isDirty),
    ) {
        DiscardGuardBackHandler(isDirty) { showDiscardDialog = true }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(start = 4.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = {
                        if (isDirty) {
                            showDiscardDialog = true
                        } else {
                            scope.launch { sheetState.hide() }.invokeOnCompletion { if (!sheetState.isVisible) onDismiss() }
                        }
                    },
                ) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close))
                }
                Text(
                    text = title,
                    // Large text gets a smaller style, so long titles still fit between Close and Save.
                    style = if (LocalDensity.current.fontScale >= LARGE_FONT_SCALE) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp)
                        .semantics { heading() },
                )
                if (onSave != null) {
                    Button(onClick = onSave, enabled = saveEnabled) { Text(saveLabel, maxLines = 1) }
                }
            }
            if (saveHint != null) {
                Text(
                    text = saveHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .widthIn(max = FORM_MAX_WIDTH_DP.dp)
                        .fillMaxWidth()
                        .padding(start = FORM_SIDE_PADDING_DP.dp, end = FORM_SIDE_PADDING_DP.dp, bottom = 4.dp),
                )
            }
            Box(modifier = Modifier.weight(1f).widthIn(max = FORM_MAX_WIDTH_DP.dp).fillMaxWidth()) { body() }
        }
    }
}

/** Lets the two fields of a [FormPair] share its width. */
interface FormPairScope {
    /** This field's share of the row. Stacked fields ignore it and take the full width. */
    fun Modifier.weight(weight: Float): Modifier = layoutId(weight)
}

private object FormPairScopeInstance : FormPairScope

/**
 * Two short fields on one row, or stacked when they wouldn't fit (see [formFieldsFitSideBySide]).
 * Give each field `Modifier.weight(...)`.
 *
 * One layout for both arrangements, so fields keep their focus and text when the window changes. (A FlowRow would
 * wrap by the text fields' default width, which never fits twice on a phone.)
 */
@Composable
fun FormPair(modifier: Modifier = Modifier, content: @Composable FormPairScope.() -> Unit) {
    val density = LocalDensity.current
    val windowWidthDp = with(density) { LocalWindowInfo.current.containerSize.width.toDp().value }
    val sideBySide = formFieldsFitSideBySide(windowWidthDp, density.fontScale)
    Layout(content = { FormPairScopeInstance.content() }, modifier = modifier.fillMaxWidth()) { fields, constraints ->
        val gap = 8.dp.roundToPx()
        val width = constraints.maxWidth
        if (sideBySide) {
            val weights = fields.map { it.layoutId as? Float ?: 1f }
            val available = width - gap * (fields.size - 1)
            val placeables = fields.mapIndexed { i, field ->
                field.measure(Constraints.fixedWidth((available * weights[i] / weights.sum()).toInt()))
            }
            layout(width, placeables.maxOfOrNull { it.height } ?: 0) {
                var x = 0
                placeables.forEach {
                    it.placeRelative(x, 0)
                    x += it.width + gap
                }
            }
        } else {
            val placeables = fields.map { it.measure(Constraints.fixedWidth(width)) }
            layout(width, placeables.sumOf { it.height } + gap * (fields.size - 1).coerceAtLeast(0)) {
                var y = 0
                placeables.forEach {
                    it.placeRelative(0, y)
                    y += it.height + gap
                }
            }
        }
    }
}

/** What to know about the [FormPair] above, across the whole form: as a field's own supporting text it would wrap in half a row. */
@Composable
fun FormHint(content: @Composable () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        ProvideTextStyle(MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant), content)
    }
}

/** A field label that stays on one line in half a row: a long one (some translations) shrinks a little before it is cut off. */
@Composable
fun FormLabel(text: String) {
    // The field animates the label's size when it floats, so that is the largest it may be right now.
    val size = LocalTextStyle.current.fontSize
    val autoSize = if (size.isSp && size > FORM_LABEL_MIN_SIZE) TextAutoSize.StepBased(minFontSize = FORM_LABEL_MIN_SIZE, maxFontSize = size, stepSize = 0.5.sp) else null
    Text(text, autoSize = autoSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
