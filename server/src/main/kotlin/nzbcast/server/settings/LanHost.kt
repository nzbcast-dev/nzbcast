package nzbcast.server.settings

import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import kotlin.io.path.Path
import kotlin.io.path.exists
import kotlin.io.path.readText

internal const val LOOPBACK_NAME = "localhost"
internal const val LOCAL_DOMAIN_SUFFIX = ".local"
private const val HOSTNAME_PATH = "/proc/sys/kernel/hostname"
private const val DOCKER_ENV_PATH = "/.dockerenv"
private const val CONTAINER_ENV_PATH = "/run/.containerenv"

// RFC 5737 documentation address; connecting a UDP socket asks the OS for the default-route interface without
// sending any packet.
private const val ROUTE_PROBE_HOST = "192.0.2.1"
private const val ROUTE_PROBE_PORT = 9

/**
 * Picks a LAN-reachable host for this machine: `<hostname>.local`, then the default-route outbound IPv4 address, then
 * the first site-local IPv4 address. Returns `null` inside a container where the local hostname and interface belong
 * to the container bridge.
 */
internal fun defaultLanHost(): String? {
    if (isRunningInContainer()) return null

    return localMdnsHostName() ?: defaultRouteIpv4Address() ?: firstLanIpv4Address()
}

internal fun selectLanIpv4Address(candidates: Sequence<InetAddress>): String? = candidates
    .filterIsInstance<Inet4Address>()
    .firstOrNull { address ->
        !address.isLoopbackAddress &&
            !address.isAnyLocalAddress &&
            !address.isLinkLocalAddress &&
            address.isSiteLocalAddress
    }
    ?.hostAddress

/** The machine's hostname in lowercase, or `null` when it cannot be read. */
internal fun machineHostName(): String? {
    // Linux has it without a DNS lookup; elsewhere, as on a Mac while developing, Java looks it up.
    return runCatching { Path(HOSTNAME_PATH).readText() }
        .recoverCatching { InetAddress.getLocalHost().hostName }
        .getOrNull()
        ?.trim()
        ?.lowercase()
        ?.takeIf { it.isNotEmpty() }
}

internal fun isRunningInContainer(): Boolean =
    Path(DOCKER_ENV_PATH).exists() || Path(CONTAINER_ENV_PATH).exists()

private fun defaultRouteIpv4Address(): String? = runCatching {
    DatagramSocket().use { socket ->
        socket.connect(
            InetAddress.getByName(ROUTE_PROBE_HOST),
            ROUTE_PROBE_PORT,
        )
        selectLanIpv4Address(sequenceOf(socket.localAddress))
    }
}.getOrNull()

private fun firstLanIpv4Address(): String? = runCatching {
    val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
    val addresses = interfaces
        .asSequence()
        .filter { networkInterface ->
            networkInterface.isUp && !networkInterface.isLoopback && !networkInterface.isVirtual
        }
        .flatMap { networkInterface -> networkInterface.inetAddresses.toList().asSequence() }

    selectLanIpv4Address(addresses)
}.getOrNull()

private fun localMdnsHostName(): String? {
    val name = machineHostName() ?: return null
    val shortName = name.substringBefore('.')

    if (shortName.isEmpty() || shortName == LOOPBACK_NAME) return null

    return "$shortName$LOCAL_DOMAIN_SUFFIX"
}
