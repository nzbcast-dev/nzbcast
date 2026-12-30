package nzbcast.server.sources

import nzbcast.shared.playback.VideoCodec

/** Video codec preference when ranking releases (NZBCAST_CODEC_PREFERENCE). */
enum class CodecPreference(
    val code: String,
    val label: String,
) {
    ANY(
        code = "",
        label = "No preference",
    ),
    PREFER_HEVC(
        code = "prefer_hevc",
        label = "Prefer HEVC (H.265)",
    ),
    PREFER_H264(
        code = "prefer_h264",
        label = "Prefer H.264 (AVC)",
    ),
    PREFER_AV1(
        code = "prefer_av1",
        label = "Prefer AV1",
    ),
    AVOID_AV1(
        code = "avoid_av1",
        label = "Avoid AV1",
    ),
    ;

    fun rank(codec: VideoCodec): Int = when (this) {
        ANY -> 0
        PREFER_HEVC -> if (codec == VideoCodec.HEVC) 0 else 1
        PREFER_H264 -> if (codec == VideoCodec.H264) 0 else 1
        PREFER_AV1 -> if (codec == VideoCodec.AV1) 0 else 1
        AVOID_AV1 -> if (codec == VideoCodec.AV1) 1 else 0
    }

    companion object {
        val DEFAULT: CodecPreference = ANY

        fun fromCode(value: String?): CodecPreference? {
            val normalized = value?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.code == normalized }
        }

        /** [DEFAULT] when the setting is blank or unknown. */
        fun fromSetting(value: String?): CodecPreference = fromCode(value) ?: DEFAULT
    }
}
