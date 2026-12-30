package com.fearmikey.garage.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fearmikey.garage.R
import com.fearmikey.garage.data.localnet.LocalNetworkAccess
import com.fearmikey.garage.notification.LocalNetworkNotifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Asks for Android 17's local network permission at the point of use (issue
 * Vectura-Garage-Server#69). A ViewModel calls [ask] when an action found that the server is on
 * the local network and the permission is missing; [LocalNetworkPermissionHandler] then shows the
 * system prompt and re-runs the action when it is granted. When it is refused, a dialog explains
 * it and offers "Open settings" instead of the old timeout.
 */
class LocalNetworkPrompt {
    data class Request(val host: String, val id: Long)

    private val _request = MutableStateFlow<Request?>(null)
    val request: StateFlow<Request?> = _request.asStateFlow()

    private var retry: (() -> Unit)? = null
    private var nextId = 1L

    /** Asks for the permission to reach [host]; [onGranted] re-runs the blocked action. */
    fun ask(host: String, onGranted: () -> Unit = {}) {
        retry = onGranted
        _request.value = Request(host, nextId++)
    }

    fun granted() {
        val r = retry
        dismiss()
        r?.invoke()
    }

    fun dismiss() {
        retry = null
        _request.value = null
    }
}

/**
 * Turns the permission on when Nearby devices is already allowed but an app update left this one
 * out ([LocalNetworkAccess.missingFromAllowedGroup]). Android grants it without showing a prompt.
 * Tried once per activity: the request itself pauses and resumes it.
 */
@Composable
fun LocalNetworkGroupRepair(onRepaired: () -> Unit) {
    val context = LocalContext.current
    val currentOnRepaired by rememberUpdatedState(onRepaired)
    var tried by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            LocalNetworkNotifier(context.applicationContext).clearAll()
            currentOnRepaired()
        }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !tried && LocalNetworkAccess.missingFromAllowedGroup(context)) {
                tried = true
                launcher.launch(LocalNetworkAccess.PERMISSION)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

@Composable
fun LocalNetworkPermissionHandler(prompt: LocalNetworkPrompt) {
    val context = LocalContext.current
    val request by prompt.request.collectAsStateWithLifecycle()
    // Survives rotation, so a recreated screen doesn't show the system prompt twice.
    var launchedId by rememberSaveable { mutableLongStateOf(0L) }
    var deniedId by rememberSaveable { mutableLongStateOf(0L) }

    // Granted here: background notices about the block are out of date.
    val onGranted = {
        LocalNetworkNotifier(context.applicationContext).clearAll()
        prompt.granted()
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onGranted() else deniedId = launchedId
    }

    LaunchedEffect(request?.id) {
        val r = request ?: return@LaunchedEffect
        if (r.id == launchedId) return@LaunchedEffect
        launchedId = r.id
        if (LocalNetworkAccess.permissionMissing(context)) launcher.launch(LocalNetworkAccess.PERMISSION) else prompt.granted()
    }

    // Back from Android settings with the permission switched on: carry on with the action.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && prompt.request.value != null && deniedId != 0L &&
                !LocalNetworkAccess.permissionMissing(context)
            ) {
                deniedId = 0L
                onGranted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val current = request
    if (current != null && deniedId == current.id) {
        AlertDialog(
            onDismissRequest = {
                deniedId = 0L
                prompt.dismiss()
            },
            title = { Text(stringResource(R.string.local_network_dialog_title)) },
            text = { Text(stringResource(R.string.local_network_dialog_text, current.host)) },
            confirmButton = {
                TextButton(onClick = {
                    // Keep the request: coming back with the permission on re-runs the action.
                    runCatching { context.startActivity(LocalNetworkAccess.appSettingsIntent(context)) }
                }) { Text(stringResource(R.string.local_network_open_settings)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    deniedId = 0L
                    prompt.dismiss()
                }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}
