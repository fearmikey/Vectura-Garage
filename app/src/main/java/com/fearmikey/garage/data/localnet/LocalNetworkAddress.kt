package com.fearmikey.garage.data.localnet

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

/** An on-link network of the phone's current connection, e.g. 192.168.1.0/24 or a LAN's IPv6 /64. */
data class OnLinkPrefix(val address: InetAddress, val prefixLength: Int)

/**
 * Decides whether a server address is on the "local network" that Android 17's local network
 * protection (ACCESS_LOCAL_NETWORK) blocks for apps that target API 37 without the permission.
 * Pure Kotlin so it is unit-tested; [LocalNetworkAccess] feeds it the DNS answer and on-link
 * prefixes on the device.
 *
 * Local: private and shared IPv4 ranges (10/8, 172.16/12, 192.168/16, 100.64/10 CGNAT, 169.254/16
 * link-local), IPv4 multicast/broadcast, IPv6 unique local (fc00::/7), link-local (fe80::/10) and
 * multicast, any address inside a prefix of the network the phone is on, and names that only
 * exist on a home network (`.local`, `.lan`, `.home.arpa`, `.internal`, `.localdomain`, single
 * labels like `nas`). A public name counts when it resolves to a local address (a home server's
 * FQDN pointing at its LAN IP). Loopback is never local: Android doesn't block it.
 */
object LocalNetworkAddress {

    private val LOCAL_SUFFIXES = listOf(".local", ".lan", ".home.arpa", ".internal", ".localdomain", ".home")

    private val IPV4_LITERAL = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

    /**
     * The host of a URL (`https://nas.example.com:8443/dav/`), a `host:port` pair (Wi-Fi OBD2
     * adapters) or a bare host, lowercased and without IPv6 brackets. Null when there is none.
     */
    fun hostOf(address: String): String? {
        val trimmed = address.trim()
        if (trimmed.isEmpty()) return null
        val host = if (trimmed.contains("://")) {
            runCatching { URI(trimmed).host }.getOrNull()
                ?: trimmed.substringAfter("://").substringBefore('/').substringAfterLast('@').let(::stripPort)
        } else {
            stripPort(trimmed.substringBefore('/'))
        }
        return host?.removePrefix("[")?.removeSuffix("]")?.trim()?.trimEnd('.')?.lowercase()?.takeIf { it.isNotEmpty() }
    }

    private fun stripPort(hostPort: String): String? = when {
        hostPort.startsWith("[") -> hostPort.substringBefore(']') + "]"
        // More than one colon and no brackets: a bare IPv6 literal, there is no port.
        hostPort.count { it == ':' } > 1 -> hostPort
        else -> hostPort.substringBefore(':')
    }.takeIf { it.isNotBlank() }

    /** True for an IPv4 or IPv6 literal (no DNS needed to know the address). */
    fun isIpLiteral(host: String): Boolean = IPV4_LITERAL.matches(host) || host.contains(':')

    /**
     * Parses an IP literal without touching DNS, or null for a name (or a malformed literal).
     */
    fun parseLiteral(host: String): InetAddress? {
        if (IPV4_LITERAL.matches(host)) {
            val parts = host.split('.').map { it.toInt() }
            if (parts.any { it > 255 }) return null
            return InetAddress.getByAddress(parts.map { it.toByte() }.toByteArray())
        }
        if (host.contains(':') && host.all { it.isLetterOrDigit() || it == ':' || it == '.' || it == '%' }) {
            // InetAddress only resolves names without a colon, so this never does a lookup.
            return runCatching { InetAddress.getByName(host) }.getOrNull()
        }
        return null
    }

    /** Names that only resolve on a home network (or through mDNS, which itself needs the permission). */
    fun isLocalName(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        if (h.isEmpty() || isIpLiteral(h)) return false
        if (h == "localhost" || h.endsWith(".localhost")) return false
        if (!h.contains('.')) return true
        return LOCAL_SUFFIXES.any { h.endsWith(it) }
    }

    /** True when Android treats traffic to [address] as local network traffic. */
    fun isLocalAddress(address: InetAddress, onLink: List<OnLinkPrefix> = emptyList()): Boolean {
        if (address.isLoopbackAddress || address.isAnyLocalAddress) return false
        val b = address.address.map { it.toInt() and 0xff }
        val local = when (address) {
            is Inet4Address -> isLocalIpv4(b)
            is Inet6Address -> isLocalIpv6(b)
            else -> false
        }
        return local || onLink.any { inPrefix(address, it) }
    }

    private fun isLocalIpv4(b: List<Int>): Boolean = when {
        b[0] == 10 -> true
        b[0] == 172 && b[1] in 16..31 -> true
        b[0] == 192 && b[1] == 168 -> true
        b[0] == 100 && b[1] in 64..127 -> true // RFC 6598 shared address space (CGNAT, Tailscale)
        b[0] == 169 && b[1] == 254 -> true
        b[0] in 224..239 -> true // multicast
        b.all { it == 255 } -> true // broadcast
        else -> false
    }

    private fun isLocalIpv6(b: List<Int>): Boolean {
        // IPv4-mapped (::ffff:a.b.c.d): judge the IPv4 address.
        if ((0 until 10).all { b[it] == 0 } && b[10] == 0xff && b[11] == 0xff) {
            val v4 = b.subList(12, 16)
            return !(v4[0] == 127 || v4.all { it == 0 }) && isLocalIpv4(v4)
        }
        return when {
            b[0] and 0xfe == 0xfc -> true // fc00::/7 unique local
            b[0] == 0xfe && b[1] and 0xc0 == 0x80 -> true // fe80::/10 link-local
            b[0] == 0xfe && b[1] and 0xc0 == 0xc0 -> true // fec0::/10 deprecated site-local
            b[0] == 0xff -> true // multicast
            else -> false
        }
    }

    private fun inPrefix(address: InetAddress, prefix: OnLinkPrefix): Boolean {
        val a = address.address
        val p = prefix.address.address
        if (a.size != p.size) return false
        // A default route (/0) would make everything local.
        if (prefix.prefixLength <= 0 || prefix.prefixLength > a.size * 8) return false
        val fullBytes = prefix.prefixLength / 8
        for (i in 0 until fullBytes) if (a[i] != p[i]) return false
        val rest = prefix.prefixLength % 8
        if (rest == 0) return true
        val mask = (0xff shl (8 - rest)) and 0xff
        return (a[fullBytes].toInt() and mask) == (p[fullBytes].toInt() and mask)
    }

    /**
     * Classifies [host] (already extracted with [hostOf]). Literals and home-network names are
     * decided without DNS; other names are looked up with [resolve] (DNS on port 53 is allowed
     * without the permission) and count as local when any answer is local. A failed lookup counts
     * as not local, so the real request reports its own error.
     */
    fun isLocalHost(
        host: String,
        onLink: List<OnLinkPrefix> = emptyList(),
        resolve: (String) -> List<InetAddress>,
    ): Boolean {
        parseLiteral(host)?.let { return isLocalAddress(it, onLink) }
        if (isIpLiteral(host)) return false
        if (host == "localhost" || host.endsWith(".localhost")) return false
        if (isLocalName(host)) return true
        val answers = runCatching { resolve(host) }.getOrDefault(emptyList())
        return answers.any { isLocalAddress(it, onLink) }
    }
}
