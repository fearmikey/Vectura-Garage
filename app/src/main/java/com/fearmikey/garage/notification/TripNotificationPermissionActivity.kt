package com.fearmikey.garage.notification

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.fearmikey.garage.service.TripTrackingService

/**
 * Asks for notifications when a trip starts without them, since the trip notification is how you
 * see that it records and stop it. The trip is already recording by then and goes on whatever the
 * answer is. After two refusals Android stops showing the question, and this closes unseen.
 *
 * An invisible activity of its own, so every way to start a trip asks the same way, and a question
 * still waiting behind the lock screen never holds up the next start.
 */
class TripNotificationPermissionActivity : ComponentActivity() {

    private val request = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Android doesn't bring back the notification the running trip posted without permission.
        if (granted && (TripTrackingService.tripState.value is TripTrackingService.TripState.Active)) {
            startService(
                Intent(this, TripTrackingService::class.java)
                    .setAction(TripTrackingService.ACTION_SHOW_NOTIFICATION),
            )
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) request.launch(POST_NOTIFICATIONS_PERMISSION)
    }

    companion object {
        /** Call right after starting a trip from an activity. Does nothing below Android 13. */
        fun askIfNeeded(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            if (ContextCompat.checkSelfPermission(context, POST_NOTIFICATIONS_PERMISSION) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            context.startActivity(
                Intent(context, TripNotificationPermissionActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
