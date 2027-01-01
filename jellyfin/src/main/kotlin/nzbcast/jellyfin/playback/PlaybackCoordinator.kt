package nzbcast.jellyfin.playback

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import nzbcast.api.NzbCore
import nzbcast.api.Outcome
import nzbcast.api.ProbedMedia
import nzbcast.api.SubtitleSelection
import nzbcast.api.TrackChoice
import nzbcast.api.TrackSelection
import nzbcast.api.languageCode
import nzbcast.api.trackKind
import nzbcast.jellyfin.TICKS_PER_SECOND
import nzbcast.jellyfin.itemRef
import nzbcast.jellyfin.playTarget
import nzbcast.jellyfin.playback.segments.MediaSegmentPage
import nzbcast.jellyfin.playback.segments.MediaSegmentType
import nzbcast.jellyfin.playback.segments.toMediaSegments
import nzbcast.jellyfin.playback.source.MediaSourceInfo
import nzbcast.jellyfin.playback.source.SUBTITLES_OFF_INDEX
import nzbcast.jellyfin.playback.source.compactLabel
import nzbcast.jellyfin.playback.source.toMediaSource
import nzbcast.jellyfin.title
import nzbcast.jellyfin.titleKey
import nzbcast.shared.catalog.TitleSummary
import nzbcast.shared.library.ProgressReport
import nzbcast.shared.playback.ClientCapabilities
import nzbcast.shared.playback.PlayRequest
import nzbcast.shared.playback.PlayResult
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.playback.Source

private val logger = KotlinLogging.logger {}
private const val MAX_REJECTED_RELEASES = 5
private const val MAX_DETAIL_SOURCES = 5
private const val MAX_EXPOSED_SOURCES = 15

/**
 * Coordinates release selection, probing, multi-source switching, segments, and progress reporting for Jellyfin
 * playback endpoints.
 */
internal class PlaybackCoordinator(
    private val core: NzbCore,
    private val sessions: PlaybackSessions,
) {
    /**
     * Top ranked unprobed sources for [target], capped to keep client item-detail menus concise. Returns null when
     * no releases are available or indexers cannot be reached, so callers keep a placeholder source.
     */
    suspend fun availableSources(
        itemId: String,
        target: PlayTarget,
        runTimeTicks: Long?,
        client: ClientCapabilities = ClientCapabilities.NONE,
    ): List<MediaSourceInfo>? {
        val ranked = rankedSources(
            target = target,
            client = client,
        )
            ?.filterNot { it.previouslyFailed }
            ?.take(MAX_DETAIL_SOURCES)
            ?: return null
        if (ranked.isEmpty()) return null

        val hasSegments = unprobedMayHaveSegments(target)
        return sessions.registerSources(
            target = target,
            sources = ranked,
        ).map { [mediaSourceId, source] ->
            source.toMediaSource(
                itemId = itemId,
                mediaSourceId = mediaSourceId,
                runTimeTicks = runTimeTicks,
                hasSegments = hasSegments,
            )
        }
    }

    /**
     * Picks (or switches to) a playable release for [target] and returns it probed first, followed by unprobed
     * alternate ranked releases so clients can switch sources in-player.
     */
    suspend fun playbackInfo(
        itemId: String,
        target: PlayTarget,
        requestedMediaSourceId: String? = null,
        client: ClientCapabilities = ClientCapabilities.NONE,
        clientKey: String? = null,
    ): PlaybackInfoResponse? {
        val requestedSourceId = requestedMediaSourceId?.let {
            sessions.sourceIdFor(
                target = target,
                mediaSourceId = it,
            )
        }

        val release = if (requestedSourceId != null) {
            playableExact(
                target = target,
                sourceId = requestedSourceId,
            )
        } else {
            playable(
                target = target,
                client = client,
            )
        } ?: return null

        sessions.recordInitialTracks(
            target = target,
            streamId = release.streamId,
            audioIndex = release.tracks.audioIndex,
            subtitleIndex = release.tracks.subtitleIndex ?: SUBTITLES_OFF_INDEX,
            clientKey = clientKey,
        )

        val hasSegments = hasSegmentsFor(
            itemId = itemId,
            target = target,
            media = release.media,
        )
        val activeSource = release.media.toMediaSource(
            itemId = itemId,
            sourceId = release.mediaSourceId,
            name = release.name?.takeIf { it.isNotBlank() } ?: itemId,
            tracks = release.tracks,
            hasSegments = hasSegments,
        )
        val alternates = alternateSources(
            itemId = itemId,
            target = target,
            activeSourceId = release.sourceId,
            runTimeTicks = activeSource.runTimeTicks,
            client = client,
        )

        return PlaybackInfoResponse(
            mediaSources = listOf(activeSource) + alternates,
            playSessionId = release.streamId,
        )
    }

    /**
     * Resolves the server stream path for [target]. Reuses the active stream when [requestedMediaSourceId] matches it,
     * starts an explicitly requested alternate when known, or ensures a default stream otherwise.
     */
    suspend fun resolveStreamPath(
        target: PlayTarget,
        requestedMediaSourceId: String? = null,
        client: ClientCapabilities = ClientCapabilities.NONE,
    ): String? {
        val active = sessions.active(target)
        if (requestedMediaSourceId != null && active?.mediaSourceId == requestedMediaSourceId) {
            return core.streamPath(active.streamId)
        }

        val requestedSourceId = requestedMediaSourceId?.let {
            sessions.sourceIdFor(
                target = target,
                mediaSourceId = it,
            )
        }
        val stream = if (requestedSourceId != null) {
            startExact(
                target = target,
                sourceId = requestedSourceId,
            )
        } else {
            ensureStream(
                target = target,
                client = client,
            )
        } ?: return null

        return core.streamPath(stream.streamId)
    }

    /** Skip segments for the active stream of episode [itemId]; empty for movies or with no active stream. */
    suspend fun mediaSegments(
        itemId: String,
        includeTypes: Set<MediaSegmentType> = emptySet(),
    ): MediaSegmentPage {
        val episode = itemRef(itemId)?.playTarget() as? PlayTarget.Episode ?: return MediaSegmentPage.EMPTY
        val active = sessions.active(episode) ?: return MediaSegmentPage.EMPTY
        (val durationSeconds, val chapters) = probedMedia(active.streamId) ?: return MediaSegmentPage.EMPTY
        val externalSegments = core.segments(
            episode = episode,
            durationSeconds = durationSeconds,
        )
        val isAnime = isAnimeEpisode(episode)

        val segments = chapters.toMediaSegments(
            itemId = itemId,
            durationSeconds = durationSeconds,
            isAnime = isAnime,
            externalSegments = externalSegments,
            fallbackOutroEnabled = core.frontendSettings().fallbackOutroEnabled,
        )
        val filtered = if (includeTypes.isEmpty()) segments else segments.filter { it.type in includeTypes }
        return MediaSegmentPage(filtered)
    }

    /** Records watch progress and any track switches for the active release of the item named in [report]. */
    suspend fun recordProgress(
        report: PlaybackProgressInfo,
        clientKey: String? = null,
    ) {
        val target = itemRef(report.itemId)?.playTarget() ?: return
        val active = sessions.active(target) ?: return
        val media = probedMedia(active.streamId) ?: return
        val title = active.title ?: core.title(target.titleKey())?.summary

        val positionTicks = report.positionTicks
        if (positionTicks != null && title != null) {
            core.recordProgress(
                ProgressReport(
                    title = title,
                    target = target,
                    positionSeconds = positionTicks.toDouble() / TICKS_PER_SECOND,
                    durationSeconds = media.durationSeconds,
                    sourceId = active.sourceId,
                ),
            )
        }

        try {
            rememberTrackChanges(
                target = target,
                active = active,
                media = media,
                report = report,
                seriesName = title?.name,
                clientKey = clientKey,
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            logger.warn(exception) { "Failed to remember track selection for $target" }
        }
    }

    private suspend fun rememberTrackChanges(
        target: PlayTarget,
        active: ActiveStream,
        media: ProbedMedia,
        report: PlaybackProgressInfo,
        seriesName: String?,
        clientKey: String?,
    ) {
        if (target !is PlayTarget.Episode) return
        if (report.audioStreamIndex == null && report.subtitleStreamIndex == null) return

        // After a release switch, the old player's last reports number the old file's tracks.
        val reportedMediaSourceId = report.mediaSourceId?.takeIf { it.isNotBlank() }
        if (reportedMediaSourceId != null && reportedMediaSourceId != active.mediaSourceId) return

        val [changed, current] = sessions.takeTrackChanges(
            target = target,
            streamId = active.streamId,
            audioIndex = report.audioStreamIndex,
            subtitleIndex = report.subtitleStreamIndex,
            clientKey = clientKey,
        )
        val audioLanguage = changed.audioIndex?.let(media::audioLanguage)
        val subtitle = changed.subtitleIndex?.let(media::subtitleSelection)
        if (audioLanguage == null && subtitle == null) return

        core.rememberTrackSelection(
            target = target,
            selection = TrackSelection(
                audioLanguage = audioLanguage,
                subtitle = subtitle,
                playingAudioLanguage = current.audioIndex?.let(media::audioLanguage),
                playingSubtitle = current.subtitleIndex?.let(media::subtitleSelection),
                seriesName = seriesName,
            ),
        )
    }

    /** Records final progress and forgets the active release for the item named in [report]. */
    suspend fun stop(
        report: PlaybackProgressInfo,
        clientKey: String? = null,
    ) {
        try {
            recordProgress(
                report = report,
                clientKey = clientKey,
            )
        } finally {
            itemRef(report.itemId)?.playTarget()?.let { sessions.forget(it) }
        }
    }

    /**
     * A release of [target] that plays with the audio and subtitles the settings ask for; null when none does. One that
     * ffprobe cannot read, or that lacks those tracks, is marked failed and the next one tried, a few times at most.
     * When ffprobe is missing or broken, gives up at once and marks nothing: every release would fail the same way.
     */
    internal suspend fun playable(
        target: PlayTarget,
        client: ClientCapabilities = ClientCapabilities.NONE,
    ): PlayableRelease? {
        var active = ensureStream(
            target = target,
            client = client,
        ) ?: return null

        for (rejected in 0..MAX_REJECTED_RELEASES) {
            val media = when (val probe = core.probe(active.streamId)) {
                is Outcome.Ok -> probe.value
                is Outcome.Unavailable -> return null
            }

            val tracks = media?.let {
                core.chooseTracks(
                    target = target,
                    media = it,
                )
            }

            if (media != null && tracks != null) {
                return PlayableRelease(
                    streamId = active.streamId,
                    sourceId = active.sourceId,
                    mediaSourceId = active.mediaSourceId,
                    name = active.releaseName,
                    media = media,
                    tracks = tracks,
                )
            }

            if (rejected == MAX_REJECTED_RELEASES) break
            if (media != null) {
                logger.warn {
                    "Stream ${active.streamId} lacks the audio or subtitle language wanted; trying another"
                }
            }

            active = replace(
                target = target,
                failedStreamId = active.streamId,
                client = client,
            ) ?: return null
        }

        return null
    }

    /** What the stream holds; null when it cannot be read, for whatever reason. */
    private suspend fun probedMedia(streamId: String): ProbedMedia? =
        (core.probe(streamId) as? Outcome.Ok)?.value

    /**
     * Starts (or reuses) the exact [sourceId] chosen by the user and probes it. Fails cleanly with null if it cannot
     * open or probe rather than silently switching to a different release.
     */
    private suspend fun playableExact(
        target: PlayTarget,
        sourceId: String,
    ): PlayableRelease? {
        val active = startExact(
            target = target,
            sourceId = sourceId,
        ) ?: return null
        val media = probedMedia(active.streamId) ?: return null
        val tracks = core.chooseTracks(
            target = target,
            media = media,
        ) ?: media.audio.firstOrNull()?.let { audio ->
            TrackChoice(
                audioIndex = audio.index,
                subtitleIndex = null,
            )
        } ?: return null

        return PlayableRelease(
            streamId = active.streamId,
            sourceId = active.sourceId,
            mediaSourceId = active.mediaSourceId,
            name = active.releaseName,
            media = media,
            tracks = tracks,
        )
    }

    /**
     * Checks whether [media] can expose skip segments without making external segment lookups during PlaybackInfo.
     */
    private suspend fun hasSegmentsFor(
        itemId: String,
        target: PlayTarget,
        media: ProbedMedia,
    ): Boolean {
        if (target !is PlayTarget.Episode) return false

        (val externalSegmentsEnabled, val fallbackOutroEnabled) = core.frontendSettings()
        if (externalSegmentsEnabled) return true

        val localSegments = media.chapters.toMediaSegments(
            itemId = itemId,
            durationSeconds = media.durationSeconds,
            isAnime = false,
            fallbackOutroEnabled = fallbackOutroEnabled,
        )
        if (localSegments.isNotEmpty()) return true
        if (media.chapters.isEmpty() || !isAnimeEpisode(target)) return false

        return media.chapters.toMediaSegments(
            itemId = itemId,
            durationSeconds = media.durationSeconds,
            isAnime = true,
            fallbackOutroEnabled = fallbackOutroEnabled,
        ).isNotEmpty()
    }

    /** Whether an unprobed source of [target] may offer skip segments, judged from settings alone. */
    private fun unprobedMayHaveSegments(target: PlayTarget): Boolean {
        if (target !is PlayTarget.Episode) return false

        (val externalSegmentsEnabled, val fallbackOutroEnabled) = core.frontendSettings()
        return externalSegmentsEnabled || fallbackOutroEnabled
    }

    private suspend fun isAnimeEpisode(episode: PlayTarget.Episode): Boolean =
        core.title(episode.titleKey())?.anime == true

    /**
     * Returns the already-active stream for [target] when one is open (shared across clients playing the same title),
     * or starts a new stream ranked for [client].
     */
    internal suspend fun ensureStream(
        target: PlayTarget,
        client: ClientCapabilities = ClientCapabilities.NONE,
    ): ActiveStream? = sessions.withTargetLock(target) {
        sessions.active(target)?.let { return@withTargetLock it }
        val detail = core.title(target.titleKey())
        start(
            request = PlayRequest(
                target = target,
                preferredSourceId = detail?.resume?.takeIf { it.target == target }?.sourceId,
                client = client,
            ),
            title = detail?.summary,
        )
    }

    internal suspend fun replace(
        target: PlayTarget,
        failedStreamId: String? = null,
        client: ClientCapabilities = ClientCapabilities.NONE,
    ): ActiveStream? = sessions.withTargetLock(target) {
        val current = sessions.active(target)
        if (failedStreamId != null && current != null && current.streamId != failedStreamId) {
            return@withTargetLock current
        }

        val previous = sessions.clear(target)
        val title = previous?.title ?: core.title(target.titleKey())?.summary

        start(
            request = PlayRequest(
                target = target,
                failedSourceId = previous?.sourceId,
                client = client,
            ),
            title = title,
        )
    }

    private suspend fun startExact(
        target: PlayTarget,
        sourceId: String,
    ): ActiveStream? = sessions.withTargetLock(target) {
        val current = sessions.active(target)
        if (current != null && current.sourceId == sourceId) return@withTargetLock current

        val title = current?.title ?: core.title(target.titleKey())?.summary
        start(
            request = PlayRequest(
                target = target,
                sourceId = sourceId,
            ),
            title = title,
        )
    }

    private suspend fun start(
        request: PlayRequest,
        title: TitleSummary?,
    ): ActiveStream? {
        val started = core.play(request) as? PlayResult.Started ?: return null
        val stream = ActiveStream(
            streamId = started.streamUrl.substringAfterLast("/"),
            sourceId = started.source.id,
            mediaSourceId = sessions.mediaSourceIdFor(
                target = request.target,
                sourceId = started.source.id,
            ),
            releaseName = started.source.compactLabel(),
            title = title,
        )
        sessions.activate(
            target = request.target,
            stream = stream,
        )
        return stream
    }

    private suspend fun alternateSources(
        itemId: String,
        target: PlayTarget,
        activeSourceId: String,
        runTimeTicks: Long?,
        client: ClientCapabilities,
    ): List<MediaSourceInfo> {
        val ranked = rankedSources(
            target = target,
            client = client,
        )
            ?.filterNot { it.previouslyFailed || it.id == activeSourceId }
            ?.take(MAX_EXPOSED_SOURCES - 1)
            .orEmpty()

        val hasSegments = unprobedMayHaveSegments(target)
        return sessions.registerSources(
            target = target,
            sources = ranked,
        ).map { [mediaSourceId, source] ->
            source.toMediaSource(
                itemId = itemId,
                mediaSourceId = mediaSourceId,
                runTimeTicks = runTimeTicks,
                hasSegments = hasSegments,
            )
        }
    }

    private suspend fun rankedSources(
        target: PlayTarget,
        client: ClientCapabilities,
    ): List<Source>? = (
        core.sources(
            target = target,
            client = client,
        ) as? Outcome.Ok
    )?.value
}

private fun ProbedMedia.audioLanguage(index: Int): String? =
    audio.firstOrNull { it.index == index && !it.commentary }?.languageCode()

private fun ProbedMedia.subtitleSelection(index: Int): SubtitleSelection? {
    if (index == SUBTITLES_OFF_INDEX) return SubtitleSelection.Off
    val track = subtitles.firstOrNull { it.index == index } ?: return null

    return SubtitleSelection.Track(
        language = track.languageCode(),
        kind = track.trackKind(),
    )
}
