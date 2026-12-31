package nzbcast.jellyfin.playback

import com.github.benmanes.caffeine.cache.Caffeine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import nzbcast.api.MediaChapter
import nzbcast.api.NzbCore
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.playback.Source
import java.security.SecureRandom
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

private const val LOCK_STRIPES = 32
private const val MEDIA_SOURCE_ID_BYTES = 16
private const val MAX_ACTIVE_STREAMS = 64L
private val ACTIVE_STREAM_TTL: Duration = Duration.ofHours(12)
private const val MAX_SOURCE_TARGETS = 500L
private val SOURCE_TARGETS_TTL: Duration = Duration.ofHours(24)
private const val DEFAULT_TRACK_CLIENT_KEY = ""

/**
 * Tracks the active stream and opaque media source ids per title. Each release gets an unguessable 32-hex
 * `mediaSourceId` that stays consistent across details, PlaybackInfo, and stream range requests, so clients can pick
 * or switch releases and reopen the active stream without re-sending an auth token.
 */
internal class PlaybackSessions(
    private val core: NzbCore,
    private val nextId: () -> String = ::randomMediaSourceId,
) {
    private val locks = List(LOCK_STRIPES) { Mutex() }
    private val activeStreams = Caffeine.newBuilder()
        .maximumSize(MAX_ACTIVE_STREAMS)
        .expireAfterAccess(ACTIVE_STREAM_TTL)
        .build<PlayTarget, ActiveStream>()
    private val sourcesByTarget = Caffeine.newBuilder()
        .maximumSize(MAX_SOURCE_TARGETS)
        .expireAfterAccess(SOURCE_TARGETS_TTL)
        .build<PlayTarget, TargetSources>()

    /** Assigns or reuses a stable opaque media source id for each release of [target]. */
    fun registerSources(
        target: PlayTarget,
        sources: List<Source>,
    ): List<Pair<String, Source>> = sources.map { source ->
        mediaSourceIdFor(
            target = target,
            sourceId = source.id,
        ) to source
    }

    /** Returns the opaque media source id for [sourceId] under [target], creating one if absent. */
    fun mediaSourceIdFor(
        target: PlayTarget,
        sourceId: String,
    ): String = sourcesByTarget
        .get(target) { TargetSources() }
        .mediaSourceIdFor(
            sourceId = sourceId,
            nextId = nextId,
        )

    /** The upstream source id mapped to [mediaSourceId] for [target], or null when unknown. */
    fun sourceIdFor(
        target: PlayTarget,
        mediaSourceId: String,
    ): String? = sourcesByTarget.getIfPresent(target)?.sourceIdFor(mediaSourceId)

    /** The active stream for [target] while still registered in the server, or null. */
    fun active(target: PlayTarget): ActiveStream? =
        activeStreams.getIfPresent(target)?.takeIf { core.isStreaming(it.streamId) }

    /** True when [mediaSourceId] names the active, still-streaming release for [target]. */
    fun hasActiveStream(
        target: PlayTarget,
        mediaSourceId: String,
    ): Boolean = active(target)?.mediaSourceId == mediaSourceId

    /** Records [stream] as the active release for [target]. */
    fun activate(
        target: PlayTarget,
        stream: ActiveStream,
    ) {
        activeStreams.put(target, stream)
    }

    /** Attaches probed [chapters] to the active stream for [target] when its [streamId] still matches. */
    fun recordChapters(
        target: PlayTarget,
        streamId: String,
        chapters: List<MediaChapter>,
    ) {
        activeStreams.asMap().computeIfPresent(target) { _, current ->
            if (current.streamId == streamId) current.copy(chapters = chapters) else current
        }
    }

    /** Records the initial chosen track indices for [clientKey] on [target] when its [streamId] still matches. */
    fun recordInitialTracks(
        target: PlayTarget,
        streamId: String,
        audioIndex: Int,
        subtitleIndex: Int,
        clientKey: String? = null,
    ) {
        val key = trackKey(clientKey)
        activeStreams.asMap().computeIfPresent(target) { _, current ->
            if (current.streamId != streamId) return@computeIfPresent current

            current.copy(
                lastTracksByClient = current.lastTracksByClient + (
                    key to TrackIndices(
                        audioIndex = audioIndex,
                        subtitleIndex = subtitleIndex,
                    )
                ),
            )
        }
    }

    /**
     * Compares reported [audioIndex] and [subtitleIndex] against [clientKey]'s last-seen track indices on [target],
     * advancing them atomically. When a dimension has no baseline yet (e.g., stream opened without PlaybackInfo),
     * seeds it without reporting a change. Returns the changed indices alongside the updated current indices.
     */
    fun takeTrackChanges(
        target: PlayTarget,
        streamId: String,
        audioIndex: Int?,
        subtitleIndex: Int?,
        clientKey: String? = null,
    ): TrackChanges {
        val key = trackKey(clientKey)
        var result = TrackChanges()

        activeStreams.asMap().computeIfPresent(target) { _, current ->
            if (current.streamId != streamId) return@computeIfPresent current

            val previous = current.lastTracksByClient[key] ?: TrackIndices()
            val changedAudio = changedIndex(
                reported = audioIndex,
                last = previous.audioIndex,
            )
            val changedSubtitle = changedIndex(
                reported = subtitleIndex,
                last = previous.subtitleIndex,
            )

            val next = TrackIndices(
                audioIndex = audioIndex ?: previous.audioIndex,
                subtitleIndex = subtitleIndex ?: previous.subtitleIndex,
            )

            result = TrackChanges(
                changed = TrackIndices(
                    audioIndex = changedAudio,
                    subtitleIndex = changedSubtitle,
                ),
                current = next,
            )

            current.copy(lastTracksByClient = current.lastTracksByClient + (key to next))
        }

        return result
    }

    /** Probed chapters for the active stream of [target], or empty when none is active or probed. */
    fun chapters(target: PlayTarget): List<MediaChapter> = active(target)?.chapters.orEmpty()

    /** Clears and returns the active stream for [target], if any. */
    fun clear(target: PlayTarget): ActiveStream? = activeStreams.asMap().remove(target)

    /** Lets go of the active release for [target] once playback stops. */
    suspend fun forget(target: PlayTarget) {
        withTargetLock(target) { activeStreams.invalidate(target) }
    }

    /** Serializes playback transitions for [target] across striped mutexes. */
    suspend inline fun <T> withTargetLock(
        target: PlayTarget,
        block: () -> T,
    ): T = locks[(target.hashCode() and Int.MAX_VALUE) % locks.size].withLock { block() }

    private class TargetSources {
        private val mediaSourceBySource = ConcurrentHashMap<String, String>()
        private val sourceByMediaSource = ConcurrentHashMap<String, String>()

        fun mediaSourceIdFor(
            sourceId: String,
            nextId: () -> String,
        ): String = mediaSourceBySource.computeIfAbsent(sourceId) {
            val id = nextId()
            sourceByMediaSource[id] = sourceId
            id
        }

        fun sourceIdFor(mediaSourceId: String): String? = sourceByMediaSource[mediaSourceId]
    }
}

private val RANDOM = SecureRandom()

private fun trackKey(clientKey: String?): String = clientKey.orEmpty().ifBlank { DEFAULT_TRACK_CLIENT_KEY }

private fun changedIndex(
    reported: Int?,
    last: Int?,
): Int? = reported?.takeIf { last != null && it != last }

private fun randomMediaSourceId(): String {
    val bytes = ByteArray(MEDIA_SOURCE_ID_BYTES)
    RANDOM.nextBytes(bytes)
    return bytes.toHexString()
}
