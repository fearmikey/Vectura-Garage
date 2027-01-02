package com.fearmikey.garage.widget

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.fearmikey.garage.MainActivity
import com.fearmikey.garage.R
import com.fearmikey.garage.autotrip.AutoTripPermissions
import com.fearmikey.garage.notification.TripNotificationPermissionActivity
import com.fearmikey.garage.service.TripLaunch
import com.fearmikey.garage.service.TripLaunchDecision
import com.fearmikey.garage.service.TripTrackingService
import com.fearmikey.garage.ui.util.AppLanguage
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Start from the Trip widget and the "Start trip" launcher shortcut (so also from routines that run
 * the shortcut). An invisible activity, so the start counts as the user opening the app: Android 12+
 * allows the foreground-service start and Android 14+ grants while-in-use location to it (a service
 * started from a background broadcast would get neither). It doesn't wait to be drawn, so it also
 * works behind the lock screen, where the app's own screen wouldn't run until the phone is unlocked.
 *
 * With precise location and a vehicle it starts recording and closes at once; the shortcut then
 * shows the vehicle's Trips tab, unless the phone is locked. Anything else (no permission, no
 * vehicle chosen, a trip already running) opens the app with [MainActivity.ACTION_START_TRIP],
 * which explains or asks instead of failing silently.
 */
class TripStartActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val requested = intent.getLongExtra(MainActivity.EXTRA_VEHICLE_ID, MainActivity.NO_VEHICLE_ID_EXTRA)
            .takeIf { it != MainActivity.NO_VEHICLE_ID_EXTRA }
        val fromShortcut = intent.action == MainActivity.ACTION_START_TRIP
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        lifecycleScope.launch {
            val entryPoint = EntryPointAccessors.fromApplication<GarageWidgetEntryPoint>(applicationContext)
            // Never a vehicle of a household this person may only view: not as the default and not as the latest trip's.
            val ids = entryPoint.vehicleRepository().getEditableVehicles().first().map { it.id }
            val vehicleId = TripLaunch.vehicleFor(requested, ids) ?: if (locked) {
                TripLaunch.vehicleWithoutAsking(
                    defaultVehicle = entryPoint.preferencesRepository().defaultVehicleId.first(),
                    latestTripVehicle = entryPoint.tripRepository().getLatestTrip(ids)?.vehicleId,
                    vehicleIds = ids,
                )
            } else {
                null
            }
            val decision = TripLaunch.decide(
                recording = TripTrackingService.tripState.value is TripTrackingService.TripState.Active,
                hasPreciseLocation = AutoTripPermissions.hasPreciseLocation(this@TripStartActivity),
                vehicleId = vehicleId,
                vehicleCount = ids.size,
            )
            if ((decision == TripLaunchDecision.START) && (vehicleId != null) && startRecording(vehicleId)) {
                if (fromShortcut && !locked) {
                    Toast.makeText(this@TripStartActivity, R.string.trip_start_started, Toast.LENGTH_SHORT).show()
                    openApp(MainActivity.ACTION_OPEN_TRIPS, vehicleId)
                }
                TripNotificationPermissionActivity.askIfNeeded(this@TripStartActivity)
            } else if ((decision != TripLaunchDecision.ALREADY_RECORDING) || !locked) {
                openApp(MainActivity.ACTION_START_TRIP, vehicleId)
            }
            finish()
        }
    }

    /** False when Android refuses the foreground start; the app then starts the trip once it's visible. */
    private fun startRecording(vehicleId: Long): Boolean = try {
        TripLaunch.startRecording(this, vehicleId)
        true
    } catch (e: IllegalStateException) { // ForegroundServiceStartNotAllowedException
        Log.w("TripStartActivity", "Trip start refused; opening the app instead", e)
        false
    }

    private fun openApp(action: String, vehicleId: Long?) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(action)
                .putExtra(MainActivity.EXTRA_VEHICLE_ID, vehicleId ?: MainActivity.NO_VEHICLE_ID_EXTRA)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }
}
