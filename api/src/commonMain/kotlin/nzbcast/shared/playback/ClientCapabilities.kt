package nzbcast.shared.playback

import kotlinx.serialization.Serializable

/**
 * Optional playback capabilities advertised by a client (bitrate ceiling and direct-play video codecs).
 *
 * [supportedVideoCodecs] distinguishes three states:
 * - `null`: not stated (inherits any cached session restriction; never penalizes on its own).
 * - empty set: explicitly unrestricted (e.g. wildcard `*`; clears any cached restriction and never penalizes).
 * - non-empty set: restricted to those codecs; known codecs outside the set are soft-demoted.
 */
@Serializable
data class ClientCapabilities(
    val maxBitrateBps: Long? = null,
    val supportedVideoCodecs: Set<VideoCodec>? = null,
) {
    /** True when [estimatedBitrateBps] exceeds [maxBitrateBps]. Neutral (false) when either value is absent. */
    fun exceedsMaxBitrate(estimatedBitrateBps: Long?): Boolean {
        val limit = maxBitrateBps?.takeIf { it > 0 } ?: return false
        return estimatedBitrateBps != null && estimatedBitrateBps > limit
    }

    /**
     * True when the client advertised a non-empty codec restriction and [codec] is a known codec not in it.
     * [VideoCodec.OTHER] is treated as unknown and never penalized.
     */
    fun isUnsupportedCodec(codec: VideoCodec): Boolean {
        val supported = supportedVideoCodecs
        if (supported.isNullOrEmpty() || codec == VideoCodec.OTHER) return false
        return codec !in supported
    }

    companion object {
        val NONE: ClientCapabilities = ClientCapabilities()
    }
}
