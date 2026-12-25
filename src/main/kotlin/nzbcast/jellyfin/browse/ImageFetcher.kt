package nzbcast.jellyfin.browse

/** Fetches an item's picture from its upstream URL. */
internal fun interface ImageFetcher {
    suspend fun fetch(
        url: String,
        headOnly: Boolean,
    ): ImageFetchResult
}
