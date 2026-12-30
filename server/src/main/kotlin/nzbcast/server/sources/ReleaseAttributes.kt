package nzbcast.server.sources

import nzbcast.shared.playback.VideoCodec

private val DOLBY_VISION = Regex("""(?i)\b(DV|DoVi|Dolby[ ._-]?Vision)\b""")
private val HDR = Regex("""(?i)\b(HDR10(P|Plus)?|HDR|HLG)\b""")
private val REMUX = Regex("""(?i)\b\w*REMUX\b""")
private val CODEC_HEVC = Regex("""(?i)\b(HEVC|[xh][ ._-]?265)\b""")
private val CODEC_H264 = Regex("""(?i)\b(AVC|[xh][ ._-]?264)\b""")
private val CODEC_AV1 = Regex("""(?i)\bAV1\b""")

/** Format attributes parsed from a release name's tag section (see [tagSection]). */
internal data class ReleaseAttributes(
    val isDolbyVision: Boolean,
    val isHdr: Boolean,
    val isRemux: Boolean,
    val codec: VideoCodec,
)

internal fun parseReleaseAttributes(tags: String): ReleaseAttributes = ReleaseAttributes(
    isDolbyVision = DOLBY_VISION.containsMatchIn(tags),
    isHdr = HDR.containsMatchIn(tags),
    isRemux = REMUX.containsMatchIn(tags),
    codec = when {
        CODEC_AV1.containsMatchIn(tags) -> VideoCodec.AV1
        CODEC_HEVC.containsMatchIn(tags) -> VideoCodec.HEVC
        CODEC_H264.containsMatchIn(tags) -> VideoCodec.H264
        else -> VideoCodec.OTHER
    },
)
