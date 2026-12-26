package com.fearmikey.garage.data.localnet

import java.io.InterruptedIOException
import java.net.NoRouteToHostException
import java.net.SocketException

/** What a failed connection most likely means under Android 17's local network protection. */
enum class LocalNetworkVerdict {
    /** The server is local and the permission is missing: Android dropped the connection. */
    BLOCKED,

    /**
     * The permission is missing and the request timed out, but the address didn't look local
     * (a VPN or unusual DNS setup). Worth a hint, not a firm claim.
     */
    MAYBE_BLOCKED,

    /** Unrelated to the permission: show the normal error. */
    NOT_BLOCKED,
}

/**
 * Maps a network failure to a [LocalNetworkVerdict]. Android 17 doesn't report a blocked TCP
 * connection as such: it shows up as a timeout (UDP and some socket calls get EPERM). So a timeout
 * or EPERM while the permission is missing is read as "blocked" for a local server. A refused
 * connection, a DNS failure, TLS or HTTP errors prove the server was reached (or never looked up),
 * so they keep their normal message.
 */
object LocalNetworkErrors {

    fun verdict(error: Throwable, permissionMissing: Boolean, hostIsLocal: Boolean): LocalNetworkVerdict {
        if (!permissionMissing || !looksBlocked(error)) return LocalNetworkVerdict.NOT_BLOCKED
        return if (hostIsLocal) LocalNetworkVerdict.BLOCKED else LocalNetworkVerdict.MAYBE_BLOCKED
    }

    /** True for the symptoms of a dropped connection: timeouts, EPERM and "no route", also wrapped. */
    fun looksBlocked(error: Throwable): Boolean {
        var e: Throwable? = error
        var depth = 0
        while (e != null && depth < 8) {
            when (e) {
                // SocketTimeoutException, and OkHttp's call timeout ("timeout"), are both InterruptedIOException.
                is InterruptedIOException -> return true
                is NoRouteToHostException -> return true
                is SocketException -> if (isEperm(e.message)) return true
            }
            if (isEperm(e.message)) return true
            e = e.cause
            depth++
        }
        return false
    }

    private fun isEperm(message: String?): Boolean =
        message != null && (message.contains("EPERM") || message.contains("Operation not permitted", ignoreCase = true))
}
