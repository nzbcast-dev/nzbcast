package nzbcast.server.sources

/** Video codec parsed from a release name's tags. */
enum class VideoCodec {
    HEVC,
    H264,
    AV1,
    OTHER,
}
