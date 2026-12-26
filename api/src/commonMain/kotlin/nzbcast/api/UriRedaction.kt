package nzbcast.api

private const val REDACTED_VALUE = "REDACTED"

private val SENSITIVE_QUERY_KEYS = setOf(
    "api_key",
    "apikey",
    "token",
    "x-emby-token",
)

/** Masks authentication query parameter values (such as `api_key` and `ApiKey`) in [uri] before logging. */
fun redactUri(uri: String): String {
    val queryIndex = uri.indexOf('?')
    if (queryIndex < 0) return uri

    val path = uri.substring(0, queryIndex)
    val rest = uri.substring(queryIndex + 1)
    val fragmentIndex = rest.indexOf('#')
    val query = if (fragmentIndex < 0) rest else rest.substring(0, fragmentIndex)
    val fragment = if (fragmentIndex < 0) "" else rest.substring(fragmentIndex)

    val redactedQuery = query.split('&').joinToString(separator = "&") { part ->
        val equalsIndex = part.indexOf('=')
        if (equalsIndex < 0) return@joinToString part
        val key = part.substring(0, equalsIndex)
        if (key.lowercase() in SENSITIVE_QUERY_KEYS) "$key=$REDACTED_VALUE" else part
    }

    return "$path?$redactedQuery$fragment"
}
