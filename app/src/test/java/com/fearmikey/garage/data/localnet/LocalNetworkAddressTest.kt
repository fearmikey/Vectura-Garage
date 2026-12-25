package com.fearmikey.garage.data.localnet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException

class LocalNetworkAddressTest {

    private fun ip(s: String): InetAddress = LocalNetworkAddress.parseLiteral(s) ?: error("not a literal: $s")

    private val noDns: (String) -> List<InetAddress> = { throw AssertionError("unexpected DNS lookup for $it") }

    private fun dns(vararg answers: Pair<String, List<String>>): (String) -> List<InetAddress> {
        val map = answers.toMap()
        return { name -> map[name]?.map(::ip) ?: throw UnknownHostException(name) }
    }

    @Test
    fun hostOfUrlsHostPortsAndBareHosts() {
        assertEquals("192.168.1.20", LocalNetworkAddress.hostOf("http://192.168.1.20:8080/"))
        assertEquals("garage.example.com", LocalNetworkAddress.hostOf("https://Garage.Example.com/dav/"))
        assertEquals("nas.lan", LocalNetworkAddress.hostOf("http://user:pw@nas.lan:5005/remote.php/dav"))
        assertEquals("192.168.0.10", LocalNetworkAddress.hostOf("192.168.0.10:35000"))
        assertEquals("fd00::5", LocalNetworkAddress.hostOf("http://[fd00::5]:8080/"))
        assertEquals("fd00::5", LocalNetworkAddress.hostOf("[fd00::5]:35000"))
        assertEquals("fe80::1", LocalNetworkAddress.hostOf("fe80::1"))
        assertEquals("homeassistant.local", LocalNetworkAddress.hostOf("homeassistant.local."))
        assertEquals("nas.lan", LocalNetworkAddress.hostOf("nas.lan:8080/dav"))
        assertNull(LocalNetworkAddress.hostOf(""))
        assertNull(LocalNetworkAddress.hostOf("   "))
    }

    @Test
    fun privateSharedAndLinkLocalIpv4AreLocal() {
        listOf(
            "10.0.0.1", "10.255.255.255", "172.16.0.1", "172.31.255.254", "192.168.1.20", "192.168.0.10",
            "100.64.0.1", "100.127.255.254", "169.254.10.20", "224.0.0.251", "255.255.255.255", "10.0.2.2",
        ).forEach { assertTrue(it, LocalNetworkAddress.isLocalAddress(ip(it))) }
    }

    @Test
    fun publicAndLoopbackIpv4AreNotLocal() {
        listOf("8.8.8.8", "1.1.1.1", "172.15.0.1", "172.32.0.1", "192.169.0.1", "100.63.255.255", "100.128.0.1", "127.0.0.1", "0.0.0.0")
            .forEach { assertFalse(it, LocalNetworkAddress.isLocalAddress(ip(it))) }
    }

    @Test
    fun ipv6UniqueLocalLinkLocalAndMulticastAreLocal() {
        listOf("fd12:3456:789a::1", "fc00::1", "fe80::1", "febf::1", "ff02::fb", "::ffff:192.168.1.5")
            .forEach { assertTrue(it, LocalNetworkAddress.isLocalAddress(ip(it))) }
        listOf("2001:4860:4860::8888", "::1", "::", "::ffff:8.8.8.8", "::ffff:127.0.0.1")
            .forEach { assertFalse(it, LocalNetworkAddress.isLocalAddress(ip(it))) }
    }

    @Test
    fun addressInsideAnOnLinkPrefixIsLocal() {
        val lan = listOf(OnLinkPrefix(ip("2a01:4f8:1:2::abcd"), 64), OnLinkPrefix(ip("203.0.113.7"), 29))
        assertTrue(LocalNetworkAddress.isLocalAddress(ip("2a01:4f8:1:2::10"), lan))
        assertFalse(LocalNetworkAddress.isLocalAddress(ip("2a01:4f8:1:3::10"), lan))
        assertTrue(LocalNetworkAddress.isLocalAddress(ip("203.0.113.1"), lan))
        assertFalse(LocalNetworkAddress.isLocalAddress(ip("203.0.113.9"), lan))
        // A default route must never make the whole internet local.
        assertFalse(LocalNetworkAddress.isLocalAddress(ip("8.8.8.8"), listOf(OnLinkPrefix(ip("0.0.0.0"), 0))))
    }

    @Test
    fun homeNetworkNamesAreLocalWithoutDns() {
        listOf("homeassistant.local", "nas.lan", "garage.home.arpa", "server.internal", "box.localdomain", "nas")
            .forEach { assertTrue(it, LocalNetworkAddress.isLocalHost(it, resolve = noDns)) }
    }

    @Test
    fun literalsAreDecidedWithoutDns() {
        assertTrue(LocalNetworkAddress.isLocalHost("192.168.1.20", resolve = noDns))
        assertFalse(LocalNetworkAddress.isLocalHost("8.8.8.8", resolve = noDns))
        assertFalse(LocalNetworkAddress.isLocalHost("127.0.0.1", resolve = noDns))
        assertFalse(LocalNetworkAddress.isLocalHost("999.1.1.1", resolve = noDns))
        assertFalse(LocalNetworkAddress.isLocalHost("localhost", resolve = noDns))
    }

    @Test
    fun publicNameResolvingToLanAddressIsLocal() {
        // The reporter's setup: an FQDN (split DNS / a public record) pointing at the server's LAN IP.
        val resolve = dns(
            "garage.example.com" to listOf("192.168.1.50"),
            "dual.example.com" to listOf("203.0.113.10", "fd00::50"),
            "cloud.example.com" to listOf("203.0.113.10"),
        )
        assertTrue(LocalNetworkAddress.isLocalHost("garage.example.com", resolve = resolve))
        assertTrue(LocalNetworkAddress.isLocalHost("dual.example.com", resolve = resolve))
        assertFalse(LocalNetworkAddress.isLocalHost("cloud.example.com", resolve = resolve))
    }

    @Test
    fun failedLookupIsNotLocal() {
        assertFalse(LocalNetworkAddress.isLocalHost("nowhere.example.com", resolve = dns()))
    }
}
