package nzbcast.shared.library

import kotlinx.serialization.Serializable
import nzbcast.shared.catalog.TitleSummary

/** Marks every episode of one [season] of [title] (all regular seasons when null) watched, or clears them. */
@Serializable
data class SeriesWatchedChange(
    val title: TitleSummary,
    val season: Int?,
    val watched: Boolean,
)
