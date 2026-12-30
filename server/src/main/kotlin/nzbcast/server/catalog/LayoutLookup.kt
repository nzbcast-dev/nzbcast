package nzbcast.server.catalog

/** Result of resolving a show's seasonal anime layout from TMDB episode groups. */
sealed interface LayoutLookup {
    /** Lookup succeeded; [layout] is null when seasonal anime is off, the show is not anime, or no group applies. */
    data class Ready(val layout: AnimeSeasonLayout?) : LayoutLookup

    /** First lookup failed due to a TMDB error and no previously cached layout exists. */
    data class Failed(val reason: String) : LayoutLookup
}
