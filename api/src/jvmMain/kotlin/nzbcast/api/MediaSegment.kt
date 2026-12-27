package nzbcast.api

/** A known intro, outro, recap, preview, or commercial span within a release. */
data class MediaSegment(
    val kind: MediaSegmentKind,
    val startSeconds: Double,
    val endSeconds: Double,
)
