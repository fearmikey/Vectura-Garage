package com.fearmikey.garage.ui.components

import android.widget.Toast
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.fearmikey.garage.R

/**
 * True below a vehicle of a household this person may only view (Vectura-Garage-Server#105). The screens
 * leave their add, edit and delete buttons out then; the database refuses such a change anyway (SyncSchema).
 */
val LocalViewOnly = compositionLocalOf { false }

/** [content] unless the vehicle is view-only. */
@Composable
fun EditOnly(content: @Composable () -> Unit) {
    if (!LocalViewOnly.current) content()
}

/** A slot such as a Scaffold's floating action button that stays empty on a view-only vehicle. */
fun editOnly(content: @Composable () -> Unit): @Composable () -> Unit = { EditOnly(content) }

/** An icon button that changes something, left out on a view-only vehicle. */
@Composable
fun EditIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    if (!LocalViewOnly.current) IconButton(onClick = onClick, content = content)
}

/** What tapping a card that opens its editor does: on a view-only vehicle it says why nothing opens. */
@Composable
fun editOnTap(onEdit: () -> Unit): () -> Unit {
    if (!LocalViewOnly.current) return onEdit
    val context = LocalContext.current
    val message = stringResource(R.string.garages_view_only_tap)
    return { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
}
