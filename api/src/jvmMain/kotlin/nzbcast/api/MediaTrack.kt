package nzbcast.api

private const val UNDEFINED_LANGUAGE = "und"

/** The track's language tag in lowercase, or null when it is missing, blank, or marked undefined. */
fun MediaTrack.languageCode(): String? = language
    ?.trim()
    ?.lowercase()
    ?.takeIf { it.isNotEmpty() && it != UNDEFINED_LANGUAGE }

/**
 * One stream inside a release, as ffprobe numbers it, with the [title] its file gives it, such as "SDH".
 */
sealed interface MediaTrack {
    val index: Int
    val codec: String
    val language: String?
    val title: String?
    val bitRate: Long?

    data class Video(
        override val index: Int,
        override val codec: String,
        override val language: String? = null,
        override val title: String? = null,
        override val bitRate: Long? = null,
        val width: Int? = null,
        val height: Int? = null,
        val profile: String? = null,
        val pixelFormat: String? = null,
        val frameRate: Double? = null,
    ) : MediaTrack

    data class Audio(
        override val index: Int,
        override val codec: String,
        override val language: String? = null,
        override val title: String? = null,
        override val bitRate: Long? = null,
        val channels: Int? = null,
        val channelLayout: String? = null,
        val sampleRate: Int? = null,
        val commentary: Boolean = false,
    ) : MediaTrack

    /**
     * A [forced] subtitle track shows only signs, songs, and the like. [hearingImpaired] marks SDH/CC tracks, and
     * [commentary] marks director or cast commentary tracks.
     */
    data class Subtitle(
        override val index: Int,
        override val codec: String,
        override val language: String? = null,
        override val title: String? = null,
        override val bitRate: Long? = null,
        val forced: Boolean = false,
        val hearingImpaired: Boolean = false,
        val commentary: Boolean = false,
    ) : MediaTrack
}
