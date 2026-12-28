package nzbcast.jellyfin.playback.segments

import kotlinx.serialization.Serializable
import nzbcast.jellyfin.TICKS_PER_SECOND
import java.util.UUID

/** One timeline segment returned by Jellyfin's `/MediaSegments/{itemId}` endpoint. */
@Serializable
internal data class MediaSegmentDto(
    val id: String,
    val itemId: String,
    val type: MediaSegmentType,
    val startTicks: Long,
    val endTicks: Long,
)

/** Converts second offsets into a [MediaSegmentDto] with Jellyfin ticks and a deterministic id. */
internal fun segmentDto(
    itemId: String,
    type: MediaSegmentType,
    startSeconds: Double,
    endSeconds: Double,
): MediaSegmentDto {
    val startTicks = (startSeconds * TICKS_PER_SECOND).toLong()
    val endTicks = (endSeconds * TICKS_PER_SECOND).toLong()
    val id = UUID.nameUUIDFromBytes("$itemId:${type.name}:$startTicks:$endTicks".toByteArray()).toString()
    return MediaSegmentDto(
        id = id,
        itemId = itemId,
        type = type,
        startTicks = startTicks,
        endTicks = endTicks,
    )
}
