package nzbcast.server.access

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.install
import io.ktor.server.response.respondText
import nzbcast.server.settings.LOCAL_DOMAIN_SUFFIX
import nzbcast.server.settings.LOOPBACK_NAME
import nzbcast.server.settings.form.isIpv6Address
import nzbcast.server.settings.machineHostName
import org.apache.commons.validator.routines.InetAddressValidator

/**
 * Refuses requests whose Host header names something other than this server: an IP address, localhost, the
 * machine's name with or without .local, or one of [extraNames]. A web page whose own name is made to point at the
 * server (DNS rebinding) would otherwise reach it from a browser on the LAN, and pass the same-origin checks.
 */
internal fun Application.knownHostsOnly(extraNames: List<String>) {
    val names = machineNames() + LOOPBACK_NAME + extraNames
    install(
        createApplicationPlugin("KnownHostsOnly") {
            onCall { call ->
                if (isKnownHost(host = call.request.headers[HttpHeaders.Host], names = names)) return@onCall
                call.respondText(
                    text = "Unknown host name. To reach the server by this name, add it to NZBCAST_HOSTNAMES.",
                    status = HttpStatusCode.Forbidden,
                )
            }
        },
    )
}

/**
 * True when [host], a Host header with or without its port, is an IP address or one of [names]. Browsers always send
 * one, so a request without it is no browser's.
 */
internal fun isKnownHost(
    host: String?,
    names: Set<String>,
): Boolean {
    val name = host?.trim()?.lowercase() ?: return true
    if (isBracketedIpv6Host(name)) return true
    val bare = name.substringBefore(':').trimEnd('.')
    return InetAddressValidator.getInstance().isValidInet4Address(bare) || bare in names
}

/** True when [host] is a bracketed IPv6 literal with an optional port, as sent in a Host header. */
private fun isBracketedIpv6Host(host: String): Boolean =
    BRACKETED_HOST.matchEntire(host)?.groupValues?.get(1)?.isIpv6Address() == true

/** The machine's name, as Avahi publishes it with .local; none when it cannot be read. */
private fun machineNames(): Set<String> {
    val name = machineHostName() ?: return emptySet()
    val shortName = name.substringBefore('.')

    return setOf(name, shortName, "$shortName$LOCAL_DOMAIN_SUFFIX")
}

/** A bracketed address, as a Host header has it, with an optional port. */
private val BRACKETED_HOST = Regex("""\[([^]]+)](?::\d+)?""")
