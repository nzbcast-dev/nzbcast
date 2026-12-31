package nzbcast.jellyfin.playback

import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.httpMethod
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import nzbcast.jellyfin.client.ClientCapabilitiesStore
import nzbcast.jellyfin.client.resolveCapabilities
import nzbcast.jellyfin.http.JellyfinPath
import nzbcast.jellyfin.http.JellyfinQuery
import nzbcast.jellyfin.http.jellyfinClientKey
import nzbcast.jellyfin.http.jellyfinDelete
import nzbcast.jellyfin.http.jellyfinGet
import nzbcast.jellyfin.http.jellyfinHead
import nzbcast.jellyfin.http.jellyfinPost
import nzbcast.jellyfin.http.query
import nzbcast.jellyfin.http.queryValues
import nzbcast.jellyfin.http.receiveJellyfin
import nzbcast.jellyfin.http.receiveOptionalJellyfin
import nzbcast.jellyfin.http.respondJellyfin
import nzbcast.jellyfin.itemRef
import nzbcast.jellyfin.playTarget
import nzbcast.jellyfin.playback.segments.MediaSegmentType
import nzbcast.shared.playback.ClientCapabilities

private const val MAX_BITRATE_TEST_BYTES = 20_000_000

/**
 * Playing an episode or a movie. PlaybackInfo picks a release and describes its tracks alongside alternate releases;
 * the client then asks for /Videos/{id}/stream, which redirects to the release's stream with its HTTP ranges.
 */
internal class PlaybackRoutes(
    private val coordinator: PlaybackCoordinator,
    private val capabilities: ClientCapabilitiesStore,
) {
    fun mount(route: Route) = with(route) {
        // Clients time this download to choose a bitrate; capped so one request cannot ask for gigabytes.
        jellyfinGet(PlaybackPath.BITRATE_TEST) {
            val size = (call.query(JellyfinQuery.SIZE)?.toIntOrNull() ?: 0).coerceIn(0, MAX_BITRATE_TEST_BYTES)
            call.respondBytes(
                bytes = ByteArray(size),
                contentType = ContentType.Application.OctetStream,
            )
        }

        for (path in PlaybackPath.PLAYING_PATHS) {
            jellyfinPost(path) {
                coordinator.recordProgress(
                    report = call.receiveJellyfin(),
                    clientKey = call.clientKey(),
                )
                call.respond(HttpStatusCode.NoContent)
            }
        }

        jellyfinPost(PlaybackPath.PLAYING_STOPPED) {
            coordinator.stop(
                report = call.receiveJellyfin(),
                clientKey = call.clientKey(),
            )
            call.respond(HttpStatusCode.NoContent)
        }

        jellyfinGet(PlaybackPath.MEDIA_SEGMENTS) { call.respondMediaSegments() }
        jellyfinDelete(PlaybackPath.ACTIVE_ENCODINGS) { call.respond(HttpStatusCode.NoContent) }

        jellyfinGet(PlaybackPath.PLAYBACK_INFO) { call.respondPlaybackInfo() }
        jellyfinPost(PlaybackPath.PLAYBACK_INFO) { call.respondPlaybackInfo() }
        jellyfinGet(PlaybackPath.VIDEO_STREAM) { call.respondStream() }
        jellyfinHead(PlaybackPath.VIDEO_STREAM) { call.respondStream() }
    }

    private suspend fun ApplicationCall.respondMediaSegments() {
        val itemId = parameters[JellyfinPath.PARAM_ITEM_ID].orEmpty()
        val includeTypes = queryValues(JellyfinQuery.INCLUDE_SEGMENT_TYPES)
            .mapNotNull(MediaSegmentType::fromQuery)
            .toSet()

        respondJellyfin(
            coordinator.mediaSegments(
                itemId = itemId,
                includeTypes = includeTypes,
            ),
        )
    }

    private suspend fun ApplicationCall.respondPlaybackInfo() {
        val itemId = parameters[JellyfinPath.PARAM_ITEM_ID].orEmpty()
        val target = itemRef(itemId)?.playTarget() ?: return respond(HttpStatusCode.NotFound)
        val body = receiveOptionalPlaybackInfo()
        val requestedSourceId = query(JellyfinQuery.MEDIA_SOURCE_ID)
            ?.takeIf { it.isNotBlank() }
            ?: body?.mediaSourceId?.takeIf { it.isNotBlank() }
        val client = resolveClientCapabilities(body)

        val info = coordinator.playbackInfo(
            itemId = itemId,
            target = target,
            requestedMediaSourceId = requestedSourceId,
            client = client,
            clientKey = clientKey(),
        ) ?: return respond(HttpStatusCode.NotFound)

        respondJellyfin(info)
    }

    private suspend fun ApplicationCall.respondStream() {
        // The path's last part is "stream", "stream.mkv", or "original.mkv": clients vary with container/download mode.
        val file = parameters[JellyfinPath.PARAM_FILE].orEmpty().lowercase()
        if (
            !file.startsWith(JellyfinPath.STREAM_FILE_PREFIX) &&
            !file.startsWith(PlaybackPath.ORIGINAL_FILE_PREFIX)
        ) {
            return respond(HttpStatusCode.NotFound)
        }

        val target = itemRef(parameters[JellyfinPath.PARAM_ITEM_ID].orEmpty())?.playTarget()
            ?: return respond(HttpStatusCode.NotFound)
        val requestedSourceId = query(JellyfinQuery.MEDIA_SOURCE_ID)?.takeIf { it.isNotBlank() }
        val client = resolveCapabilities(capabilities)

        val path = coordinator.resolveStreamPath(
            target = target,
            requestedMediaSourceId = requestedSourceId,
            client = client,
        ) ?: return respond(HttpStatusCode.NotFound)

        respondRedirect(path)
    }

    private fun ApplicationCall.clientKey(): String? = jellyfinClientKey(
        headers = request.headers,
        query = request.queryParameters,
    )

    private fun ApplicationCall.resolveClientCapabilities(body: PlaybackInfoRequest?): ClientCapabilities {
        val clientKey = clientKey()
        val profile = body?.parsedDeviceProfile()?.toClientCapabilities()
        if (clientKey != null && profile != null && profile != ClientCapabilities.NONE) {
            capabilities.record(
                clientKey = clientKey,
                capabilities = capabilities.resolve(
                    clientKey = clientKey,
                    override = profile,
                ),
            )
        }

        val queryBitrate = query(JellyfinQuery.MAX_STREAMING_BITRATE)?.toLongOrNull()?.takeIf { it > 0 }
        val bodyBitrate = body?.parsedMaxStreamingBitrate()
        val override = ClientCapabilities(
            maxBitrateBps = queryBitrate ?: bodyBitrate ?: profile?.maxBitrateBps,
            supportedVideoCodecs = profile?.supportedVideoCodecs,
        )
        return capabilities.resolve(
            clientKey = clientKey,
            override = override,
        )
    }

    private suspend fun ApplicationCall.receiveOptionalPlaybackInfo(): PlaybackInfoRequest? {
        if (request.httpMethod != HttpMethod.Post) return null
        return receiveOptionalJellyfin("PlaybackInfo")
    }
}
