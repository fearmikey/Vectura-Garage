package com.fearmikey.garage.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.fearmikey.garage.MainActivity
import com.fearmikey.garage.R
import com.fearmikey.garage.data.localnet.LocalNetworkAccess
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Background sync can't show a permission prompt, so when Android 17 blocks a scheduled sync or
 * backup to a local server (missing local network permission) this posts one notification per
 * feature that names the permission and opens the app's Android settings, or the app itself when
 * settings already show Nearby devices as allowed (opening it is the fix). It is posted once per
 * blocked spell: not again on every 15-minute run, only after a run of that feature succeeded
 * and a later one is blocked again.
 */
@Singleton
class LocalNetworkNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    enum class Feature(val notificationId: Int, @StringRes val labelRes: Int) {
        GARAGE_SYNC(3101, R.string.local_network_feature_sync),
        WEBDAV(3102, R.string.local_network_feature_webdav),
        LUBELOGGER(3103, R.string.local_network_feature_lubelogger),
    }

    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    private val notificationManager: NotificationManager
        get() = context.getSystemService(NotificationManager::class.java)

    /** A background run of [feature] was blocked trying to reach [host]. */
    fun notifyBlocked(feature: Feature, host: String) {
        if (prefs.getBoolean(feature.name, false)) return
        val canPost = ContextCompat.checkSelfPermission(context, POST_NOTIFICATIONS_PERMISSION) == PackageManager.PERMISSION_GRANTED
        // Remember it even when notifications are off: the status line in settings still says why.
        prefs.edit { putBoolean(feature.name, true) }
        if (!canPost) return
        ensureChannel()
        // Nearby devices already allowed: settings has nothing to switch on, opening the app fixes it.
        val fixedInApp = LocalNetworkAccess.missingFromAllowedGroup(context)
        val tapIntent = if (fixedInApp) {
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        } else {
            LocalNetworkAccess.appSettingsIntent(context)
        }
        val textRes = if (fixedInApp) R.string.local_network_notification_text_open_app else R.string.local_network_notification_text
        val pendingIntent = PendingIntent.getActivity(
            context,
            feature.notificationId,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = context.getString(textRes, context.getString(feature.labelRes), host)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_reminder)
            .setContentTitle(context.getString(R.string.local_network_notification_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        runCatching { notificationManager.notify(feature.notificationId, notification) }
    }

    /** [feature] reached its server (or no longer needs the permission): drop the notice and re-arm it. */
    fun clear(feature: Feature) {
        if (!prefs.getBoolean(feature.name, false)) return
        prefs.edit { remove(feature.name) }
        runCatching { notificationManager.cancel(feature.notificationId) }
    }

    /** The permission was granted in the app: drop every notice (the next blocked spell notifies again). */
    fun clearAll() = Feature.entries.forEach(::clear)

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.local_network_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.local_network_channel_description) }
        notificationManager.createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_ID = "sync_problems"
        private const val PREFS = "local_network_alert_state"
    }
}
