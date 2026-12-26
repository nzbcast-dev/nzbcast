package nzbcast.shared.library

import kotlinx.serialization.Serializable
import nzbcast.shared.catalog.TitleSummary
import nzbcast.shared.playback.PlayTarget

/** Where playback of [target] stopped. [title] lets the server list the title without asking TMDB again. */
@Serializable
data class ProgressReport(
    val title: TitleSummary,
    val target: PlayTarget,
    val positionSeconds: Double,
    val durationSeconds: Double,
    /** The release that played, so a resume can ask for it again. */
    val sourceId: String? = null,
)
