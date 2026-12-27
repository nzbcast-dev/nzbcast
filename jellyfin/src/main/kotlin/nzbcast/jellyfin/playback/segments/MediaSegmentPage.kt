package nzbcast.jellyfin.playback.segments

import kotlinx.serialization.Serializable

/** Paged response for Jellyfin's `/MediaSegments/{itemId}` endpoint. */
@Serializable
internal data class MediaSegmentPage(
    val items: List<MediaSegmentDto>,
    val totalRecordCount: Int = items.size,
    val startIndex: Int = 0,
) {
    companion object {
        val EMPTY = MediaSegmentPage(emptyList())
    }
}
