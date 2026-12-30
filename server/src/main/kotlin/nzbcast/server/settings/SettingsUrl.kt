package nzbcast.server.settings

import nzbcast.server.SERVER_PORT
import nzbcast.server.settings.form.isIpv6Address
import org.apache.commons.validator.routines.InetAddressValidator
import java.net.InetAddress

private const val SCHEME_HTTP = "http"
private const val SCHEME_HTTPS = "https"
private const val DEFAULT_HTTP_PORT = 80
private const val LOOPBACK_SUFFIX = ".localhost"
private const val LOOPBACK_IPV4_PREFIX = "127."
private const val LINK_LOCAL_IPV4_PREFIX = "169.254."
private const val UNSPECIFIED_IPV4 = "0.0.0.0"
private const val UNSAFE_HOST_CHARACTERS = "/?#@\\%"

/**
 * Resolves a phone-reachable URL for `/settings`. Keeps the request's Host header when it is already a reachable
 * non-loopback address (including `.local` mDNS names, LAN IPs, and FQDNs); otherwise falls back to [fallbackHost] on
 * [defaultPort] or [configuredHostNames] over HTTP so scanning from a local browser still reaches the server.
 */
internal fun resolvePhoneSettingsUrl(
    requestHost: String?,
    scheme: String,
    configuredHostNames: List<String>,
    inContainer: Boolean = false,
    defaultPort: Int = SERVER_PORT,
    fallbackHost: () -> String? = ::defaultLanHost,
): String? {
    val effectiveScheme = scheme.normalizeScheme()
    val sanitizedRequestHost = requestHost.sanitizeHostHeader()

    if (sanitizedRequestHost != null && !sanitizedRequestHost.isUnreachableHost()) {
        return "$effectiveScheme://$sanitizedRequestHost$ROUTE_SETTINGS"
    }

    val directLanHost = if (inContainer) {
        null
    } else {
        fallbackHost()
            .sanitizeHostHeader()
            ?.takeUnless { candidate -> candidate.isUnreachableHost() }
    }
    if (directLanHost != null) {
        return directLanHost.toHttpSettingsUrl(port = defaultPort)
    }

    val configuredHost = configuredHostNames
        .asSequence()
        .mapNotNull { candidate -> candidate.sanitizeHostHeader() }
        .firstOrNull { candidate -> !candidate.isUnreachableHost() }
        ?: return null

    val configuredPort = sanitizedRequestHost?.explicitPort() ?: defaultPort

    return configuredHost.toHttpSettingsUrl(port = configuredPort)
}

internal fun resolveRequestScheme(
    forwardedProto: String?,
    localScheme: String,
): String {
    val forwarded = forwardedProto
        ?.substringBefore(',')
        ?.trim()
        ?.lowercase()

    if (forwarded == SCHEME_HTTP || forwarded == SCHEME_HTTPS) return forwarded

    return localScheme.normalizeScheme()
}

private fun String.toHttpSettingsUrl(port: Int): String =
    "$SCHEME_HTTP://${formatHttpAuthority(port = port)}$ROUTE_SETTINGS"

private fun String.normalizeScheme(): String {
    val normalized = trim().lowercase()

    return if (normalized == SCHEME_HTTPS) SCHEME_HTTPS else SCHEME_HTTP
}

private fun String?.sanitizeHostHeader(): String? {
    val trimmed = this?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val hasUnsafeCharacters = trimmed.any { character ->
        character.isWhitespace() || character in UNSAFE_HOST_CHARACTERS
    }

    return if (hasUnsafeCharacters) null else trimmed
}

private fun String.isUnreachableHost(): Boolean {
    val bare = extractBareHost().lowercase().trimEnd('.')

    if (bare.isEmpty()) return true
    if (bare == LOOPBACK_NAME || bare.endsWith(LOOPBACK_SUFFIX)) return true
    if (InetAddressValidator.getInstance().isValidInet4Address(bare)) {
        return bare.startsWith(LOOPBACK_IPV4_PREFIX) ||
            bare.startsWith(LINK_LOCAL_IPV4_PREFIX) ||
            bare == UNSPECIFIED_IPV4
    }
    if (bare.isIpv6Address()) {
        return runCatching {
            val address = InetAddress.getByName(bare)
            address.isLoopbackAddress || address.isAnyLocalAddress || address.isLinkLocalAddress
        }.getOrDefault(true)
    }

    return false
}

private fun String.extractBareHost(): String {
    if (startsWith('[')) {
        val closing = indexOf(']')

        return if (closing > 1) substring(1, closing) else ""
    }
    if (isIpv6Address()) return this

    return substringBefore(':')
}

private fun String.explicitPort(): Int? {
    if (isIpv6Address()) return null

    return substringAfterLast(']')
        .substringAfterLast(
            delimiter = ':',
            missingDelimiterValue = "",
        )
        .toIntOrNull()
        ?.takeIf { it in MIN_PORT..MAX_PORT }
}

private fun String.formatHttpAuthority(port: Int): String {
    val includePort = port != DEFAULT_HTTP_PORT

    if (startsWith('[')) {
        val hasPort = substringAfter(
            delimiter = ']',
            missingDelimiterValue = "",
        ).startsWith(':')

        return if (hasPort || !includePort) this else "$this:$port"
    }
    if (isIpv6Address()) {
        return if (includePort) "[$this]:$port" else "[$this]"
    }
    if (':' in this) return this

    return if (includePort) "$this:$port" else this
}
