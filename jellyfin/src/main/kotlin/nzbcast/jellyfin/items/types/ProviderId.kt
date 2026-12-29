package nzbcast.jellyfin.items.types

/** External metadata provider keys in Jellyfin's `ProviderIds` map. */
internal object ProviderId {
    const val TMDB = "Tmdb"
    const val IMDB = "Imdb"
}

/** Builds Jellyfin's `ProviderIds` map with TMDB and, when known, IMDb. */
internal fun providerIds(
    tmdbId: Int,
    imdbId: String? = null,
): Map<String, String> = buildMap {
    this[ProviderId.TMDB] = tmdbId.toString()
    imdbId?.let { this[ProviderId.IMDB] = it }
}
