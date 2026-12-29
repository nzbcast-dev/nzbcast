package nzbcast.jellyfin.items

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import nzbcast.jellyfin.ItemRef
import nzbcast.jellyfin.JellyfinServer
import nzbcast.jellyfin.TICKS_PER_MINUTE
import nzbcast.jellyfin.TICKS_PER_SECOND
import nzbcast.jellyfin.id
import nzbcast.jellyfin.items.images.ImageType
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.jellyfin.items.types.BaseItemKind
import nzbcast.jellyfin.items.types.ExternalUrl
import nzbcast.jellyfin.items.types.JellyfinMediaType
import nzbcast.jellyfin.items.types.LocationType
import nzbcast.jellyfin.items.types.externalUrls
import nzbcast.jellyfin.items.types.providerIds
import nzbcast.jellyfin.playback.source.MediaSourceInfo
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.catalog.TitleDetail
import nzbcast.shared.catalog.TitleSummary

/** A movie item in Jellyfin browse, search and detail responses. */
@Serializable
@SerialName("Movie")
internal data class MovieItem(
    override val id: String,
    override val name: String,
    val parentId: String = ItemRef.MoviesView.id(),
    override val productionYear: Int? = null,
    override val premiereDate: String? = null,
    override val overview: String? = null,
    override val genres: List<String>? = null,
    override val communityRating: Double? = null,
    override val criticRating: Int? = null,
    override val officialRating: String? = null,
    /** Only sorted by, not sent: a client would offer to list the studio's titles. */
    @Transient
    override val studio: String? = null,
    override val runTimeTicks: Long? = null,
    val mediaType: JellyfinMediaType = JellyfinMediaType.VIDEO,
    override val isFolder: Boolean = false,
    override val serverId: String = JellyfinServer.ID,
    override val locationType: LocationType = LocationType.FILE_SYSTEM,
    val container: String = DEFAULT_CONTAINER,
    val path: String? = null,
    val providerIds: Map<String, String> = emptyMap(),
    val externalUrls: List<ExternalUrl>? = null,
    val canDelete: Boolean = false,
    val canDownload: Boolean = false,
    val imageTags: Map<ImageType, String> = emptyMap(),
    val backdropImageTags: List<String> = emptyList(),
    val primaryImageAspectRatio: Double? = null,
    override val userData: UserItemDataDto? = null,
    /** Placeholder until PlaybackInfo picks and probes a release. */
    val mediaSources: List<MediaSourceInfo>? = null,
    /** Probed chapter markers when a stream for this movie is active. */
    val chapters: List<ChapterInfo>? = null,
) : TitleItem {
    override val kind: BaseItemKind get() = BaseItemKind.MOVIE
}

/** Builds a [MovieItem] from a summary, remembering its poster and backdrop in [images]. */
internal fun TitleSummary.toMovieItem(images: ItemImages): MovieItem {
    val id = ItemRef.Movie(tmdbId).id()
    val safeName = name.safePathPart()
    val itemPath = "/Movies/$safeName/$safeName.mkv"

    return MovieItem(
        id = id,
        name = name,
        productionYear = year,
        premiereDate = releaseDate?.let(::premiereDate),
        path = itemPath,
        providerIds = providerIds(tmdbId = tmdbId),
        imageTags = listOfNotNull(
            images.put(
                itemId = id,
                kind = ImageType.PRIMARY,
                url = posterUrl,
            )?.let { ImageType.PRIMARY to it },
        ).toMap(),
        backdropImageTags = listOfNotNull(
            images.put(
                itemId = id,
                kind = ImageType.BACKDROP,
                url = backdropUrl,
            ),
        ),
        primaryImageAspectRatio = POSTER_ASPECT_RATIO,
        userData = UserItemDataDto(key = id),
        mediaSources = listOf(
            placeholderSource(
                id = id,
                name = name,
                runTimeTicks = null,
                path = itemPath,
            ),
        ),
    )
}

/** Builds the viewer's [UserItemDataDto] for this movie without registering images. */
internal fun TitleDetail.toMovieUserData(): UserItemDataDto {
    val id = ItemRef.Movie(summary.tmdbId).id()
    val runTimeTicks = runtimeMinutes?.let { it * TICKS_PER_MINUTE }
    val resumeSeconds = resume?.takeIf { it.target is PlayTarget.Movie }?.positionSeconds ?: 0.0

    return UserItemDataDto(
        key = id,
        played = watched,
        lastPlayedDate = lastPlayedAt?.let(::jellyfinDateTime),
        isFavorite = inMyList,
        playbackPositionTicks = (resumeSeconds * TICKS_PER_SECOND).toLong(),
        playedPercentage = runTimeTicks?.takeIf { it > 0 }?.let { resumeSeconds * TICKS_PER_SECOND * 100 / it },
    )
}

/** Builds a [MovieItem] from full title details, remembering its artwork in [images]. */
internal fun TitleDetail.toMovieItem(images: ItemImages): MovieItem {
    val id = ItemRef.Movie(summary.tmdbId).id()
    val base = summary.toMovieItem(images)
    val runTimeTicks = runtimeMinutes?.let { it * TICKS_PER_MINUTE }

    return base.copy(
        overview = overview,
        genres = genres,
        communityRating = ratings.communityRating(),
        criticRating = ratings.rottenTomatoesPercent,
        officialRating = officialRating,
        studio = studio,
        runTimeTicks = runTimeTicks,
        providerIds = providerIds(
            tmdbId = summary.tmdbId,
            imdbId = imdbId,
        ),
        externalUrls = externalUrls(
            type = MediaType.MOVIE,
            tmdbId = summary.tmdbId,
            imdbId = imdbId,
        ),
        backdropImageTags = listOfNotNull(
            images.put(
                itemId = id,
                kind = ImageType.BACKDROP,
                url = backdropUrl ?: summary.backdropUrl,
            ),
        ),
        imageTags = listOfNotNull(
            images.put(
                itemId = id,
                kind = ImageType.PRIMARY,
                url = summary.posterUrl,
            )?.let { ImageType.PRIMARY to it },
            images.put(
                itemId = id,
                kind = ImageType.LOGO,
                url = logoUrl,
            )?.let { ImageType.LOGO to it },
        ).toMap(),
        userData = toMovieUserData(),
        mediaSources = listOf(
            placeholderSource(
                id = id,
                name = summary.name,
                runTimeTicks = runTimeTicks,
                path = base.path,
            ),
        ),
    )
}
