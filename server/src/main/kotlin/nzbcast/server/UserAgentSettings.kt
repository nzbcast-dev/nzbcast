package nzbcast.server

import nzbcast.server.settings.MAX_USER_AGENT_LENGTH

private val PRINTABLE_ASCII_RANGE = '\u0020'..'\u007e'

/**
 * Outbound HTTP `User-Agent` headers per service group. Defaults use conventional client or browser strings
 * rather than advertising NzbCast.
 */
data class UserAgentSettings(
    val indexerQuery: String = DEFAULT_INDEXER_QUERY,
    val indexerGrab: String = DEFAULT_INDEXER_GRAB,
    val metadata: String = DEFAULT_BROWSER,
    val segments: String = DEFAULT_BROWSER,
) {
    fun indexerQueryFor(override: String?): String = override ?: indexerQuery

    fun indexerGrabFor(override: String?): String = override ?: indexerGrab

    companion object {
        const val DEFAULT_INDEXER_QUERY = "Prowlarr/1.32.2"
        const val DEFAULT_INDEXER_GRAB = "SABnzbd/4.4.1"
        const val DEFAULT_BROWSER =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        val DEFAULT = UserAgentSettings()

        /** Returns a human-readable validation error when [rawValue] is not a valid printable ASCII User-Agent. */
        internal fun validationError(
            rawValue: String?,
            label: String,
        ): String? {
            if (rawValue.isNullOrEmpty()) return null

            if (rawValue.any { it !in PRINTABLE_ASCII_RANGE }) {
                return "$label must contain only printable ASCII characters."
            }

            if (rawValue.trim().length > MAX_USER_AGENT_LENGTH) {
                return "$label must be at most $MAX_USER_AGENT_LENGTH characters."
            }

            return null
        }
    }
}
