package nzbcast.jellyfin.client

import kotlinx.serialization.Serializable
import nzbcast.shared.playback.ClientCapabilities
import nzbcast.shared.playback.VideoCodec

private const val VIDEO_PROFILE_TYPE = "Video"
private const val WILDCARD_CODEC = "*"

private val VIDEO_CODEC_ALIASES: Map<String, VideoCodec> = mapOf(
    "hevc" to VideoCodec.HEVC,
    "h265" to VideoCodec.HEVC,
    "h.265" to VideoCodec.HEVC,
    "x265" to VideoCodec.HEVC,
    "h264" to VideoCodec.H264,
    "avc" to VideoCodec.H264,
    "h.264" to VideoCodec.H264,
    "x264" to VideoCodec.H264,
    "av1" to VideoCodec.AV1,
)

/** Subset of a Jellyfin DeviceProfile used for gentle bitrate and video codec ranking. */
@Serializable
internal data class DeviceProfileDto(
    val maxStreamingBitrate: Long? = null,
    val directPlayProfiles: List<DirectPlayProfileDto?>? = null,
) {
    fun toClientCapabilities(): ClientCapabilities {
        val bitrate = maxStreamingBitrate?.takeIf { it > 0 }
        val videoProfiles = directPlayProfiles.orEmpty().filterNotNull().filter {
            it.type.equals(
                other = VIDEO_PROFILE_TYPE,
                ignoreCase = true,
            )
        }

        return ClientCapabilities(
            maxBitrateBps = bitrate,
            supportedVideoCodecs = parseSupportedCodecs(videoProfiles),
        )
    }
}

/**
 * Returns `null` when video codecs are not stated (or only unmapped codecs are listed), `emptySet()` when a video
 * profile explicitly accepts every codec (blank or `*`), or the set of known supported codecs otherwise.
 */
private fun parseSupportedCodecs(videoProfiles: List<DirectPlayProfileDto>): Set<VideoCodec>? {
    if (videoProfiles.isEmpty()) return null

    val tokens = videoProfiles.map { profile ->
        profile.videoCodec
            .orEmpty()
            .split(',')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
    }
    if (tokens.any { it.isEmpty() || WILDCARD_CODEC in it }) return emptySet()

    val mapped = tokens
        .flatten()
        .mapNotNull(VIDEO_CODEC_ALIASES::get)
        .toSet()
    return mapped.ifEmpty { null }
}
