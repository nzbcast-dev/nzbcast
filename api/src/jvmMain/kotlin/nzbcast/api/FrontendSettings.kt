package nzbcast.api

/**
 * Frontend-facing server preferences configured in settings and read across the [NzbCore] boundary.
 */
data class FrontendSettings(
    val serverName: String = DEFAULT_SERVER_NAME,
    val animeLibraryEnabled: Boolean = true,
    val externalSegmentsEnabled: Boolean = true,
    val fallbackOutroEnabled: Boolean = true,
    val metadataUserAgent: String? = null,
) {
    companion object {
        const val DEFAULT_SERVER_NAME = "NzbCast"
    }
}
