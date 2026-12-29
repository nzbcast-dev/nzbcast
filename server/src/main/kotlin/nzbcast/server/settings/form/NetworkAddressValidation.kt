package nzbcast.server.settings.form

import nzbcast.server.settings.MAX_PORT
import nzbcast.server.settings.MIN_PORT
import org.apache.commons.validator.routines.InetAddressValidator
import java.net.URI

internal fun String.isValidHttpUrl(): Boolean {
    if (isEmpty() || any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f }) return false
    val lower = lowercase()
    if (!lower.startsWith(HTTP_SCHEME_PREFIX) && !lower.startsWith(HTTPS_SCHEME_PREFIX)) return false
    val uri = runCatching { URI(this) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme != HTTP_SCHEME && scheme != HTTPS_SCHEME) return false
    val rawHost = uri.host?.takeIf { it.isNotBlank() } ?: return false
    val host = if (rawHost.startsWith('[') && rawHost.endsWith(']')) {
        val bare = rawHost.substring(
            1,
            rawHost.length - 1,
        )
        if (':' !in bare) return false
        bare
    } else {
        rawHost
    }
    if (!host.isValidHostOrIp()) return false
    if (uri.port != -1 && uri.port !in MIN_PORT..MAX_PORT) return false
    return true
}

internal fun String.isValidHostOrIp(): Boolean {
    if (isEmpty() || length > MAX_HOSTNAME_LENGTH) return false
    if (any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7f }) return false
    if ("://" in this || '/' in this || '?' in this || '#' in this || '@' in this) return false
    if ('[' in this || ']' in this) return false

    if (':' in this) return isIpv6Address()
    if (all { it.isDigit() || it == '.' } && '.' in this) {
        return InetAddressValidator.getInstance().isValidInet4Address(this)
    }
    return isValidHostname()
}

/** True for an IPv6 address with an optional zone. The validator alone also takes prefix lengths and any zone text. */
internal fun String.isIpv6Address(): Boolean =
    IPV6_CHARACTERS.matches(this) && InetAddressValidator.getInstance().isValidInet6Address(this)

private fun String.isValidHostname(): Boolean {
    if (startsWith('.') || endsWith('.')) return false
    if (all { it.isDigit() }) return false
    return split('.').all { label ->
        label.length in 1..MAX_HOSTNAME_LABEL_LENGTH && HOSTNAME_LABEL.matches(label)
    }
}

private const val MAX_HOSTNAME_LENGTH = 253
private const val MAX_HOSTNAME_LABEL_LENGTH = 63
private const val HTTP_SCHEME = "http"
private const val HTTPS_SCHEME = "https"
private const val HTTP_SCHEME_PREFIX = "http://"
private const val HTTPS_SCHEME_PREFIX = "https://"

private val IPV6_CHARACTERS = Regex("""[0-9a-fA-F:.]+(%[0-9a-zA-Z._-]+)?""")
private val HOSTNAME_LABEL = Regex("""[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?""")
