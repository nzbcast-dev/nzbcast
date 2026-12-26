package nzbcast.shared.library

import kotlinx.serialization.Serializable
import nzbcast.shared.catalog.TitleSummary
import nzbcast.shared.playback.PlayTarget

/** Marks [target] of [title] watched, or clears its progress when [watched] is false. */
@Serializable
data class WatchedChange(
    val title: TitleSummary,
    val target: PlayTarget,
    val watched: Boolean,
)
