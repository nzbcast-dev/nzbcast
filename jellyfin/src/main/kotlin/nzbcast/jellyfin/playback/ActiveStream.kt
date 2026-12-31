package nzbcast.jellyfin.playback

import nzbcast.api.MediaChapter
import nzbcast.shared.catalog.TitleSummary

/** The release currently streaming for a title, paired with its Jellyfin media source id. */
internal data class ActiveStream(
    val streamId: String,
    val sourceId: String,
    val mediaSourceId: String,
    val releaseName: String?,
    val title: TitleSummary? = null,
    val chapters: List<MediaChapter> = emptyList(),
    val lastTracksByClient: Map<String, TrackIndices> = emptyMap(),
)
