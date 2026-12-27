package nzbcast.server.playback.segments

import kotlinx.serialization.Serializable
import nzbcast.api.MediaSegment
import nzbcast.api.MediaSegmentKind

private const val TYPE_OP = "op"
private const val TYPE_MIXED_OP = "mixed-op"
private const val TYPE_ED = "ed"
private const val TYPE_MIXED_ED = "mixed-ed"
private const val TYPE_RECAP = "recap"

/** The subset of `https://api.aniskip.com/v2/skip-times/{malId}/{episode}` JSON that NzbCast uses. */
@Serializable
internal data class AniSkipResponse(
    val found: Boolean = false,
    val results: List<Result> = emptyList(),
) {
    @Serializable
    data class Result(
        val interval: Interval? = null,
        val skipType: String? = null,
    )

    @Serializable
    data class Interval(
        val startTime: Double? = null,
        val endTime: Double? = null,
    )
}

internal fun AniSkipResponse.toMediaSegments(): List<MediaSegment> {
    if (!found) return emptyList()

    return results.mapNotNull { it.toMediaSegment() }
}

private fun AniSkipResponse.Result.toMediaSegment(): MediaSegment? {
    val kind = when (skipType?.lowercase()) {
        TYPE_OP,
        TYPE_MIXED_OP -> MediaSegmentKind.INTRO
        TYPE_ED,
        TYPE_MIXED_ED -> MediaSegmentKind.OUTRO
        TYPE_RECAP -> MediaSegmentKind.RECAP
        else -> return null
    }
    val start = interval?.startTime ?: return null
    val end = interval.endTime ?: return null
    val isValidRange = start in 0.0..<end
    if (!isValidRange) return null

    return MediaSegment(
        kind = kind,
        startSeconds = start,
        endSeconds = end,
    )
}
