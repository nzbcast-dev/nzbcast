package nzbcast.server.settings

import nzbcast.server.UserAgentSettings

/**
 * Single definition for each outbound HTTP User-Agent setting, driving environment parsing, validation,
 * form persistence, and the Access & Network tab's collapsed Outbound HTTP section.
 */
internal enum class UserAgentSetting(
    val key: String,
    val label: String,
    val default: String,
    val hint: String,
) {
    INDEXER_QUERY(
        key = KEY_NZBCAST_INDEXER_QUERY_USER_AGENT,
        label = "Indexer query User-Agent",
        default = UserAgentSettings.DEFAULT_INDEXER_QUERY,
        hint = "Used for Newznab searches and capability checks unless overridden on an indexer.",
    ),
    INDEXER_GRAB(
        key = KEY_NZBCAST_INDEXER_GRAB_USER_AGENT,
        label = "Indexer grab User-Agent",
        default = UserAgentSettings.DEFAULT_INDEXER_GRAB,
        hint = "Used when downloading NZB files from indexers unless overridden on an indexer.",
    ),
    METADATA(
        key = KEY_NZBCAST_METADATA_USER_AGENT,
        label = "Metadata User-Agent",
        default = UserAgentSettings.DEFAULT_BROWSER,
        hint = "Used for TMDB metadata, artwork, and OMDb requests.",
    ),
    SEGMENTS(
        key = KEY_NZBCAST_SEGMENTS_USER_AGENT,
        label = "Skip segments User-Agent",
        default = UserAgentSettings.DEFAULT_BROWSER,
        hint = "Used for IntroDB, AniSkip, and anime episode-list requests.",
    ),
    ;
}

internal const val LABEL_INDEXER_QUERY_USER_AGENT = "Query User-Agent"
internal const val LABEL_INDEXER_GRAB_USER_AGENT = "Grab User-Agent"
