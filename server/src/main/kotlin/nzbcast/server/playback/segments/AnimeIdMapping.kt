package nzbcast.server.playback.segments

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One mapping entry returned by `https://arm.haglund.dev/api/v2/themoviedb`. */
@Serializable
internal data class AnimeIdMapping(
    @SerialName("myanimelist")
    val myAnimeListId: Int? = null,
)
