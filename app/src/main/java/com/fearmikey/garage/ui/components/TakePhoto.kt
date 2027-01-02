package com.fearmikey.garage.ui.components

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.fearmikey.garage.R
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Photos taken for a form with the phone's camera app. They wait in the cache until the form is
 * saved (which stores a copy) or closed, and are then [discard]ed.
 */
object CapturedPhotos {
    /** The matching `cache-path` in res/xml/file_paths.xml. */
    private const val DIR = "captured"
    private const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
    private val NAME_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ROOT)

    private fun dir(context: Context) = File(context.cacheDir, DIR)

    private fun authority(context: Context) = "${context.packageName}.fileprovider"

    /** An empty file for the camera app to write to. Also drops photos left over from a form that was never closed. */
    internal fun create(context: Context): Uri {
        val dir = dir(context).apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        val file = File(dir, fileName(LocalDateTime.now()) { File(dir, it).exists() })
        file.createNewFile()
        return FileProvider.getUriForFile(context, authority(context), file)
    }

    /** The name shown for the photo, e.g. "receipt_20261231_143012.jpg"; numbered when [isTaken]. */
    internal fun fileName(time: LocalDateTime, isTaken: (String) -> Boolean): String {
        val base = "receipt_${NAME_FORMAT.format(time)}"
        return generateSequence(1) { it + 1 }
            .map { if (it == 1) "$base.jpg" else "${base}_$it.jpg" }
            .first { !isTaken(it) }
    }

    private fun fileOf(context: Context, uri: Uri): File? =
        uri.takeIf { it.authority == authority(context) && it.pathSegments.firstOrNull() == DIR }
            ?.lastPathSegment
            ?.let { File(dir(context), File(it).name) }

    /** False when the camera app reported success without writing a photo. */
    internal fun hasContent(context: Context, uri: Uri): Boolean = (fileOf(context, uri)?.length() ?: 0L) > 0L

    /** Deletes the photos among [uris]; files picked from other apps are left alone. */
    fun discard(context: Context, uris: List<Uri>) {
        uris.forEach { fileOf(context, it)?.delete() }
    }
}

/** What a form needs for its "Take photo" button; see [rememberTakePhoto]. */
class TakePhotoState(
    /** The camera permission was refused, so the form should say why nothing opened. */
    val isPermissionDenied: Boolean,
    val launch: () -> Unit,
)

/** ACTION_IMAGE_CAPTURE with the write grant spelled out instead of relying on the system adding it. */
private class TakePictureWithGrant : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent = super.createIntent(context, input).apply {
        clipData = ClipData.newRawUri("", input)
        addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}

/**
 * Takes a photo with the phone's camera app and passes its uri to [onPhoto]. Null when the phone has no
 * camera app, so the button isn't offered.
 *
 * Android refuses to open the camera app for an app that declares the camera permission (Vectura Garage
 * does, for scanning) without holding it, so it's asked for on the first use. The photo is still
 * delivered when Android recreated the form while the camera was open.
 */
@Composable
fun rememberTakePhoto(onPhoto: (Uri) -> Unit): TakePhotoState? {
    val context = LocalContext.current
    val resources = LocalResources.current
    val currentOnPhoto by rememberUpdatedState(onPhoto)
    var pending by rememberSaveable { mutableStateOf<Uri?>(null) }
    var isDenied by rememberSaveable { mutableStateOf(false) }

    fun isGranted() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    val camera = rememberLauncherForActivityResult(TakePictureWithGrant()) { isSaved ->
        pending?.let { uri ->
            if (isSaved && CapturedPhotos.hasContent(context, uri)) currentOnPhoto(uri) else CapturedPhotos.discard(context, listOf(uri))
        }
        pending = null
    }

    fun openCamera() {
        val uri = CapturedPhotos.create(context)
        pending = uri
        try {
            camera.launch(uri)
        } catch (_: ActivityNotFoundException) {
            pending = null
            CapturedPhotos.discard(context, listOf(uri))
            Toast.makeText(context, resources.getString(R.string.photo_camera_failed), Toast.LENGTH_LONG).show()
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        isDenied = !granted
        if (granted) openCamera()
    }
    // Allowed in Android's settings meanwhile: the explanation goes.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (isGranted()) isDenied = false }

    val hasCameraApp = remember(context) {
        Intent(MediaStore.ACTION_IMAGE_CAPTURE).resolveActivity(context.packageManager) != null
    }
    if (!hasCameraApp) return null
    return TakePhotoState(isPermissionDenied = isDenied) {
        if (isGranted()) openCamera() else permission.launch(Manifest.permission.CAMERA)
    }
}
