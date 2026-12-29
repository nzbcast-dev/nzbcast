package nzbcast.jellyfin.items

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import nzbcast.jellyfin.ItemRef
import nzbcast.jellyfin.JellyfinServer
import nzbcast.jellyfin.TICKS_PER_MINUTE
import nzbcast.jellyfin.id
import nzbcast.jellyfin.items.images.ImageType
import nzbcast.jellyfin.items.images.ItemImages
import nzbcast.jellyfin.items.types.BaseItemKind
import nzbcast.jellyfin.items.types.ExternalUrl
import nzbcast.jellyfin.items.types.LocationType
import nzbcast.jellyfin.items.types.externalUrls
import nzbcast.jellyfin.items.types.providerIds
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.catalog.TitleDetail
import nzbcast.shared.catalog.TitleSummary

/** A TV series item in Jellyfin browse, search and detail responses. */
@Serializable
@SerialName("Series")
internal data class SeriesItem(
    override val id: String,
    override val name: String,
    val parentId: String = ItemRef.ShowsView.id(),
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
    val dateLastMediaAdded: String? = null,
    override val runTimeTicks: Long? = null,
    val childCount: Int? = null,
    override val isFolder: Boolean = true,
    override val serverId: String = JellyfinServer.ID,
    override val locationType: LocationType = LocationType.FILE_SYSTEM,
    val providerIds: Map<String, String> = emptyMap(),
    val externalUrls: List<ExternalUrl>? = null,
    val canDelete: Boolean = false,
    val canDownload: Boolean = false,
    val imageTags: Map<ImageType, String> = emptyMap(),
    val backdropImageTags: List<String> = emptyList(),
    val primaryImageAspectRatio: Double? = null,
    override val userData: UserItemDataDto? = null,
) : TitleItem {
    override val kind: BaseItemKind get() = BaseItemKind.SERIES
}

/** Builds a [SeriesItem] from a summary, remembering its poster and backdrop in [images]. */
internal fun TitleSummary.toSeriesItem(images: ItemImages): SeriesItem {
    val id = ItemRef.Series(tmdbId).id()
    return SeriesItem(
        id = id,
        name = name,
        productionYear = year,
        premiereDate = releaseDate?.let(::premiereDate),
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
    )
}

/** Builds the viewer's [UserItemDataDto] for this series without registering images. */
internal fun TitleDetail.toSeriesUserData(): UserItemDataDto = UserItemDataDto(
    key = ItemRef.Series(summary.tmdbId).id(),
    played = watched,
    lastPlayedDate = lastPlayedAt?.let(::jellyfinDateTime),
    isFavorite = inMyList,
)

/** Builds a [SeriesItem] from full title details, remembering its artwork in [images]. */
internal fun TitleDetail.toSeriesItem(
    images: ItemImages,
    animeLibraryEnabled: Boolean = true,
): SeriesItem {
    val id = ItemRef.Series(summary.tmdbId).id()
    val base = summary.toSeriesItem(images)
    return base.copy(
        parentId = libraryView(animeLibraryEnabled = animeLibraryEnabled).id,
        overview = overview,
        genres = genres,
        communityRating = ratings.communityRating(),
        criticRating = ratings.rottenTomatoesPercent,
        officialRating = officialRating,
        studio = studio,
        dateLastMediaAdded = latestEpisodeDate?.let(::premiereDate),
        runTimeTicks = runtimeMinutes?.let { it * TICKS_PER_MINUTE },
        childCount = seasons.count { it.number > 0 },
        providerIds = providerIds(
            tmdbId = summary.tmdbId,
            imdbId = imdbId,
        ),
        externalUrls = externalUrls(
            type = MediaType.SHOW,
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
        imageTags = base.imageTags +
            listOfNotNull(
                images.put(
                    itemId = id,
                    kind = ImageType.LOGO,
                    url = logoUrl,
                )?.let { ImageType.LOGO to it },
            ),
        userData = toSeriesUserData(),
    )
}
