package com.fearmikey.garage.data.localnet

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.fearmikey.garage.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetAddress

/**
 * Android 17's local network permission (issue Vectura-Garage-Server#69). The app targets API 37,
 * so without ACCESS_LOCAL_NETWORK every connection to a server on the user's own network (Garage
 * Server, WebDAV, LubeLogger, a Wi-Fi OBD2 adapter) silently times out. Android shows it under
 * "Nearby devices", the same group as the Bluetooth permissions.
 *
 * Callers check [blockedHost] before connecting, so a missing permission is reported at once
 * (and asked for in the foreground) instead of after a 30 second timeout. On Android 16 and lower
 * the permission doesn't exist and nothing here ever blocks.
 */
object LocalNetworkAccess {

    /** `Manifest.permission.ACCESS_LOCAL_NETWORK` (API 37). */
    @SuppressLint("InlinedApi")
    const val PERMISSION: String = android.Manifest.permission.ACCESS_LOCAL_NETWORK

    /** Android enforces the permission from API 37 (Android 17) for apps that target it. */
    val isEnforced: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN

    fun permissionMissing(context: Context): Boolean =
        isEnforced && ContextCompat.checkSelfPermission(context, PERMISSION) != PackageManager.PERMISSION_GRANTED

    /**
     * The permission is missing although Android settings already show Nearby devices as allowed.
     * Happens when Bluetooth was allowed (OBD2) in a version from before this permission was
     * declared: an update doesn't add it to an allowed group. Settings has nothing to switch on
     * then, but requesting it in the app grants it without a prompt.
     */
    @SuppressLint("InlinedApi")
    fun missingFromAllowedGroup(context: Context): Boolean = isMissingFromAllowedGroup(
        permissionMissing = permissionMissing(context),
        nearbyGranted = listOf(android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.BLUETOOTH_SCAN)
            .map { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED },
    )

    internal fun isMissingFromAllowedGroup(permissionMissing: Boolean, nearbyGranted: List<Boolean>): Boolean =
        permissionMissing && nearbyGranted.any { it }

    /** Prefixes of every network the phone is on, so a LAN's public IPv6 /64 counts as local too. */
    @Suppress("DEPRECATION")
    fun onLinkPrefixes(context: Context): List<OnLinkPrefix> = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        cm.allNetworks.flatMap { network ->
            cm.getLinkProperties(network)?.linkAddresses.orEmpty().map { OnLinkPrefix(it.address, it.prefixLength) }
        }
    }.getOrDefault(emptyList())

    /** Blocking: may do a DNS lookup. Call off the main thread. */
    fun isLocalHostBlocking(context: Context, host: String): Boolean =
        LocalNetworkAddress.isLocalHost(host, onLinkPrefixes(context)) { name -> InetAddress.getAllByName(name).toList() }

    /**
     * The host of [address] (URL, `host:port` or host) when connecting to it would be blocked
     * because the permission is missing; null when the connection may go ahead.
     */
    suspend fun blockedHost(context: Context, address: String?): String? {
        if (address.isNullOrBlank() || !permissionMissing(context)) return null
        val host = LocalNetworkAddress.hostOf(address) ?: return null
        val local = withContext(Dispatchers.IO) { isLocalHostBlocking(context, host) }
        return host.takeIf { local }
    }

    /**
     * After a failed request to [address]: a message that names the missing permission when the
     * failure looks like Android's block, or null to keep the normal error.
     *
     * @param original the normal message, extended with a hint for [LocalNetworkVerdict.MAYBE_BLOCKED].
     */
    suspend fun describeFailure(context: Context, address: String?, error: Throwable, original: String): LocalNetworkFailure? {
        if (address.isNullOrBlank() || !permissionMissing(context) || !LocalNetworkErrors.looksBlocked(error)) return null
        val host = LocalNetworkAddress.hostOf(address) ?: return null
        val local = withContext(Dispatchers.IO) { isLocalHostBlocking(context, host) }
        return when (LocalNetworkErrors.verdict(error, permissionMissing = true, hostIsLocal = local)) {
            LocalNetworkVerdict.BLOCKED -> LocalNetworkFailure(host, blockedMessage(context, host), blocked = true)
            LocalNetworkVerdict.MAYBE_BLOCKED -> LocalNetworkFailure(
                host,
                original + " " + context.getString(R.string.local_network_maybe_blocked_hint),
                blocked = false,
            )
            LocalNetworkVerdict.NOT_BLOCKED -> null
        }
    }

    /** "Vectura Garage can't reach <host> because the local network permission (Nearby devices) is off." */
    fun blockedMessage(context: Context, host: String): String = context.getString(R.string.local_network_blocked, host)

    /** The app's page in Android settings (Permissions > Nearby devices). */
    fun appSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** A failure caused (or probably caused) by the missing permission. [blocked]: certain enough to prompt. */
data class LocalNetworkFailure(val host: String, val message: String, val blocked: Boolean)
