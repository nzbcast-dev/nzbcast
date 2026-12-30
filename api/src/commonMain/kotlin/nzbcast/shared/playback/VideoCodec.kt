package nzbcast.shared.playback

import kotlinx.serialization.Serializable

/** Video codec parsed from a release name's tags or advertised by a client. */
@Serializable
enum class VideoCodec {
    HEVC,
    H264,
    AV1,
    OTHER,
}
