package nzbcast.server.playback.segments

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import nzbcast.api.MediaSegment
import nzbcast.api.MediaSegmentKind

/** The subset of `https://api.introdb.app/segments` JSON that NzbCast uses. */
@Serializable
internal data class IntroDbResponse(
    val intro: Span? = null,
    val recap: Span? = null,
    val outro: Span? = null,
) {
    @Serializable
    data class Span(
        @SerialName("start_sec")
        val startSeconds: Double? = null,
        @SerialName("end_sec")
        val endSeconds: Double? = null,
    )
}

internal fun IntroDbResponse.toMediaSegments(): List<MediaSegment> = listOfNotNull(
    recap?.toSegment(MediaSegmentKind.RECAP),
    intro?.toSegment(MediaSegmentKind.INTRO),
    outro?.toSegment(MediaSegmentKind.OUTRO),
)

private fun IntroDbResponse.Span.toSegment(kind: MediaSegmentKind): MediaSegment? {
    val start = startSeconds ?: return null
    val end = endSeconds ?: return null
    val isValidRange = start in 0.0..<end
    if (!isValidRange) return null

    return MediaSegment(
        kind = kind,
        startSeconds = start,
        endSeconds = end,
    )
}
