package nzbcast.server

/**
 * One Newznab indexer: its API address, key, optional display name, enabled state, timeout, and User-Agent overrides.
 */
data class IndexerSettings(
    val url: String,
    val apiKey: String,
    val name: String? = null,
    val enabled: Boolean = true,
    val timeoutSeconds: Int = 15,
    val queryUserAgent: String? = null,
    val grabUserAgent: String? = null,
)
