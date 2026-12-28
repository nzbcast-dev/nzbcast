package nzbcast.server.settings

/**
 * Single definition for each advanced playback/library tuning setting, driving parsing, validation, form persistence,
 * and the Playback tab's collapsed Advanced section.
 */
internal enum class TuningSetting(
    val key: String,
    val label: String,
    val unit: String?,
    val default: Int,
    val range: IntRange,
    val hint: String,
) {
    FAILURE_TTL_DAYS(
        key = "NZBCAST_FAILURE_TTL_DAYS",
        label = "Failed release expiry",
        unit = "days",
        default = 14,
        range = 1..365,
        hint = "Days before dead releases and unavailable titles expire (1 to 365).",
    ),
    WATCHED_PERCENT(
        key = "NZBCAST_WATCHED_PERCENT",
        label = "Watched threshold",
        unit = "%",
        default = 90,
        range = 50..99,
        hint = "Playback percentage that marks a title watched (50 to 99).",
    ),
    PREWARM_PERCENT(
        key = "NZBCAST_PREWARM_PERCENT",
        label = "Pre-warm threshold",
        unit = "%",
        default = 85,
        range = 75..99,
        hint = "Episode progress that triggers next-episode search (75 to 99).",
    ),
    PROBE_TIMEOUT_SECONDS(
        key = "NZBCAST_PROBE_TIMEOUT_SECONDS",
        label = "Probe timeout",
        unit = "seconds",
        default = 60,
        range = 30..300,
        hint = "Seconds to wait when inspecting streams with ffprobe (30 to 300). " +
            "A release that takes longer is marked failed.",
    ),
    PARALLEL_ATTEMPTS(
        key = "NZBCAST_PARALLEL_ATTEMPTS",
        label = "Parallel release attempts",
        unit = null,
        default = 3,
        range = 1..10,
        hint = "Releases tried at once when starting playback. " +
            "Each one can count against your indexer's daily limit (1 to 10).",
    ),
    ;

    val fieldLabel: String
        get() = if (unit == null) label else "$label ($unit)"
}
