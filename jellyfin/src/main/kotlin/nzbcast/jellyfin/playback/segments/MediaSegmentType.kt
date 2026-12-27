package nzbcast.jellyfin.playback.segments

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Kinds of timeline segments Jellyfin's Media Segments API understands. */
@Serializable
internal enum class MediaSegmentType {
    @SerialName("Intro")
    INTRO,

    @SerialName("Outro")
    OUTRO,

    @SerialName("Recap")
    RECAP,

    @SerialName("Preview")
    PREVIEW,

    @SerialName("Commercial")
    COMMERCIAL,
    ;

    companion object {
        fun fromQuery(value: String): MediaSegmentType? =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }
    }
}
