package nzbcast.jellyfin.playback

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import nzbcast.jellyfin.client.DeviceProfileDto
import nzbcast.jellyfin.http.JellyfinJson

/**
 * Optional JSON body sent by Jellyfin clients on POST /Items/{itemId}/PlaybackInfo.
 * [maxStreamingBitrate] and [deviceProfile] stay raw JSON so a malformed hint never drops [mediaSourceId].
 */
@Serializable
internal data class PlaybackInfoRequest(
    val mediaSourceId: String? = null,
    val maxStreamingBitrate: JsonElement? = null,
    val deviceProfile: JsonElement? = null,
) {
    fun parsedMaxStreamingBitrate(): Long? = (maxStreamingBitrate as? JsonPrimitive)
        ?.takeUnless { it.isString }
        ?.doubleOrNull
        ?.toLong()
        ?.takeIf { it > 0 }

    fun parsedDeviceProfile(): DeviceProfileDto? {
        val raw = deviceProfile ?: return null
        return try {
            JellyfinJson.decodeFromJsonElement<DeviceProfileDto>(raw)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
