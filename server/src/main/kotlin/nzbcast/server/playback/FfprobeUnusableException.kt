package nzbcast.server.playback

/** ffprobe is missing, broken or stopped from outside, as opposed to working and failing to read a release. */
internal class FfprobeUnusableException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)
