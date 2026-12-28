package nzbcast.server.catalog.tmdb

import kotlinx.serialization.Serializable

@Serializable
data class TmdbImages(
    val logos: List<TmdbImage> = emptyList(),
) {
    /**
     * TMDB lists logos best-voted first: the best one in [preferredLanguage] when given, else English, else the best
     * one without words in a language. SVG logos are asked for as PNG, which TMDB renders on request so every client
     * can decode them.
     */
    fun logoPath(preferredLanguage: String? = null): String? {
        val preferred = preferredLanguage?.takeIf { it.isNotBlank() }
        val chosen = preferred?.let { language -> logos.firstOrNull { it.language == language } }
            ?: logos.firstOrNull { it.language == DEFAULT_LOGO_LANGUAGE }
            ?: logos.firstOrNull { it.language == null }
        return chosen
            ?.filePath
            ?.replace(Regex("\\.svg$"), ".png")
    }
}

private const val DEFAULT_LOGO_LANGUAGE = "en"
