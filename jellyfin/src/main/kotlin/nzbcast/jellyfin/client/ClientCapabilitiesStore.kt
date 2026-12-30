package nzbcast.jellyfin.client

import com.github.benmanes.caffeine.cache.Caffeine
import io.ktor.server.application.ApplicationCall
import nzbcast.jellyfin.http.jellyfinClientKey
import nzbcast.shared.playback.ClientCapabilities
import java.time.Duration

private const val MAX_CLIENT_PROFILES = 256L
private val CLIENT_PROFILE_TTL: Duration = Duration.ofHours(24)

/**
 * In-memory cache of Jellyfin client bitrate and codec capabilities keyed by `DeviceId`.
 * Shared across `/` and `/jellyfin` mounts so capabilities reported at sign-in or PlaybackInfo inform later item
 * details and playback requests.
 */
internal class ClientCapabilitiesStore {
    private val byClient = Caffeine.newBuilder()
        .maximumSize(MAX_CLIENT_PROFILES)
        .expireAfterAccess(CLIENT_PROFILE_TTL)
        .build<String, ClientCapabilities>()

    /**
     * Replaces any cached capabilities for [clientKey]. Recording [ClientCapabilities.NONE] clears a stale profile
     * (for example when a client switches to an unrestricted player).
     */
    fun record(
        clientKey: String,
        capabilities: ClientCapabilities,
    ) {
        val key = clientKey.trim()
        if (key.isEmpty()) return
        if (capabilities == ClientCapabilities.NONE) {
            byClient.invalidate(key)
        } else {
            byClient.put(key, capabilities)
        }
    }

    /**
     * Resolves capabilities for [clientKey], letting any stated field in [override] take precedence over the cached
     * session value (`supportedVideoCodecs == null` inherits cached; `emptySet()` explicitly clears a cached
     * restriction).
     */
    fun resolve(
        clientKey: String?,
        override: ClientCapabilities = ClientCapabilities.NONE,
    ): ClientCapabilities {
        val cached = clientKey
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let(byClient::getIfPresent)
            ?: ClientCapabilities.NONE

        val bitrate = override.maxBitrateBps?.takeIf { it > 0 } ?: cached.maxBitrateBps
        val codecs = override.supportedVideoCodecs ?: cached.supportedVideoCodecs
        if (bitrate == null && codecs == null) return ClientCapabilities.NONE

        return ClientCapabilities(
            maxBitrateBps = bitrate,
            supportedVideoCodecs = codecs,
        )
    }
}

/** Resolves cached client capabilities for this Jellyfin HTTP call. */
internal fun ApplicationCall.resolveCapabilities(store: ClientCapabilitiesStore): ClientCapabilities = store.resolve(
    clientKey = jellyfinClientKey(
        headers = request.headers,
        query = request.queryParameters,
    ),
)
