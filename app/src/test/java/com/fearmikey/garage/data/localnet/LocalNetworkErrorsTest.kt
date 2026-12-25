package com.fearmikey.garage.data.localnet

import com.fearmikey.garage.ui.components.LocalNetworkPrompt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

class LocalNetworkErrorsTest {

    private fun verdict(e: Throwable, missing: Boolean = true, local: Boolean = true) =
        LocalNetworkErrors.verdict(e, permissionMissing = missing, hostIsLocal = local)

    @Test
    fun timeoutToLocalServerWithoutPermissionIsBlocked() {
        // What issue #69's reporter saw: "The server took too long to respond."
        assertEquals(LocalNetworkVerdict.BLOCKED, verdict(SocketTimeoutException("connect timed out")))
        // OkHttp's call timeout.
        assertEquals(LocalNetworkVerdict.BLOCKED, verdict(InterruptedIOException("timeout")))
        assertEquals(LocalNetworkVerdict.BLOCKED, verdict(NoRouteToHostException()))
    }

    @Test
    fun epermIsBlockedAlsoWhenWrapped() {
        assertEquals(LocalNetworkVerdict.BLOCKED, verdict(SocketException("sendto failed: EPERM (Operation not permitted)")))
        assertEquals(LocalNetworkVerdict.BLOCKED, verdict(IOException("sync failed", SocketTimeoutException())))
        assertEquals(LocalNetworkVerdict.BLOCKED, verdict(RuntimeException(IOException("connect failed: EPERM"))))
    }

    @Test
    fun withPermissionNothingIsBlocked() {
        assertEquals(LocalNetworkVerdict.NOT_BLOCKED, verdict(SocketTimeoutException(), missing = false))
        assertEquals(LocalNetworkVerdict.NOT_BLOCKED, verdict(SocketException("EPERM"), missing = false))
    }

    @Test
    fun errorsThatProveTheServerWasReachedOrNeverLookedUpKeepTheirMessage() {
        assertEquals(LocalNetworkVerdict.NOT_BLOCKED, verdict(ConnectException("Connection refused")))
        assertEquals(LocalNetworkVerdict.NOT_BLOCKED, verdict(UnknownHostException("nas.example.com")))
        assertEquals(LocalNetworkVerdict.NOT_BLOCKED, verdict(SSLHandshakeException("bad cert")))
        assertEquals(LocalNetworkVerdict.NOT_BLOCKED, verdict(IllegalArgumentException("bad url")))
        assertEquals(LocalNetworkVerdict.NOT_BLOCKED, verdict(IOException("HTTP 500")))
    }

    @Test
    fun timeoutToAddressThatDidNotLookLocalIsOnlyAHint() {
        assertEquals(LocalNetworkVerdict.MAYBE_BLOCKED, verdict(SocketTimeoutException(), local = false))
        assertEquals(LocalNetworkVerdict.NOT_BLOCKED, verdict(ConnectException(), local = false))
    }

    @Test
    fun promptRerunsTheActionOnlyWhenGranted() {
        val prompt = LocalNetworkPrompt()
        var runs = 0
        prompt.ask("192.168.1.20") { runs++ }
        assertEquals("192.168.1.20", prompt.request.value?.host)
        prompt.granted()
        assertEquals(1, runs)
        assertNull(prompt.request.value)

        prompt.ask("nas.lan") { runs++ }
        val first = prompt.request.value?.id
        prompt.dismiss()
        assertNull(prompt.request.value)
        prompt.granted() // nothing pending any more
        assertEquals(1, runs)

        prompt.ask("nas.lan") { runs++ }
        assertNotEquals(first, prompt.request.value?.id)
    }
}
