package com.fearmikey.garage.widget

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.fearmikey.garage.R
import com.fearmikey.garage.service.TripTrackingService
import com.fearmikey.garage.ui.util.AppLanguage
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The "Stop trip" launcher shortcut: saves the running trip at once, without the question the
 * notification and the widget ask, because a routine can't answer it (owner-approved exception,
 * docs/DECISIONS.md D27). Nothing is deleted. Invisible, and works behind the lock screen.
 *
 * With no trip running it only says so. A trip left behind by a killed process is saved, as on a
 * visit to the Trips tab.
 */
class TripStopActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val wasRecording = TripTrackingService.tripState.value is TripTrackingService.TripState.Active
            val saved = if (wasRecording) {
                startService(
                    Intent(this@TripStopActivity, TripTrackingService::class.java)
                        .setAction(TripTrackingService.ACTION_STOP),
                )
                // The service reports Stopped only once the trip is saved.
                withTimeoutOrNull(SAVE_TIMEOUT_MILLIS) {
                    TripTrackingService.tripState.first { it is TripTrackingService.TripState.Stopped }
                } != null
            } else {
                EntryPointAccessors.fromApplication<GarageWidgetEntryPoint>(applicationContext)
                    .tripRecoveryManager().recoverOrphanedTrip() != null
            }
            val message = if (saved) R.string.trip_stop_saved else R.string.trip_stop_not_recording
            // When the trip couldn't be saved, the service has said so itself.
            val failed = wasRecording && !TripTrackingService.lastTripSaved
            if (!failed && (saved || (TripTrackingService.tripState.value is TripTrackingService.TripState.Stopped))) {
                Toast.makeText(this@TripStopActivity, message, Toast.LENGTH_SHORT).show()
            }
            finish()
        }
    }

    private companion object {
        const val SAVE_TIMEOUT_MILLIS = 5_000L
    }
}
