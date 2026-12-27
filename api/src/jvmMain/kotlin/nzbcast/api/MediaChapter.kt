package nzbcast.api

/** A chapter marker read from a release by ffprobe. */
data class MediaChapter(
    val title: String?,
    val startSeconds: Double,
    val endSeconds: Double,
)
