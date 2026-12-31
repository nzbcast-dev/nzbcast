package nzbcast.server.settings

internal const val ALWAYS_SUBTITLE_MODE = "always"
internal const val INDEXERS_ERROR_FIELD = "INDEXERS"

internal const val CLEAR_PREFIX = "CLEAR_"
internal const val INDEXER_PREFIX = "NEWZNAB_"
internal const val BLOCK_PREFIX = "USENET_BLOCK_"

internal const val SUFFIX_NAME = "NAME"
internal const val SUFFIX_URL = "URL"
internal const val SUFFIX_API_KEY = "API_KEY"
internal const val SUFFIX_ENABLED = "ENABLED"
internal const val SUFFIX_TIMEOUT = "TIMEOUT"
internal const val SUFFIX_QUERY_USER_AGENT = "QUERY_USER_AGENT"
internal const val SUFFIX_GRAB_USER_AGENT = "GRAB_USER_AGENT"
internal const val SUFFIX_SOURCE_SLOT = "SOURCE_SLOT"
internal const val SUFFIX_HOST = "HOST"
internal const val SUFFIX_PORT = "PORT"
internal const val SUFFIX_TLS = "TLS"
internal const val SUFFIX_USER = "USER"
internal const val SUFFIX_PASS = "PASS"
internal const val SUFFIX_CONNECTIONS = "CONNECTIONS"
internal const val SUFFIX_QUOTA_GB = "QUOTA_GB"

internal const val DEFAULT_USENET_PORT = 563
internal const val PLAIN_NNTP_PORT = 119
internal const val MIN_PORT = 1
internal const val MAX_PORT = 65535
internal const val DEFAULT_USENET_CONNECTIONS = 20
internal const val DEFAULT_BLOCK_CONNECTIONS = 10
internal const val MIN_CONNECTIONS = 1
internal const val MAX_CONNECTIONS = 200
internal const val DEFAULT_INDEXER_TIMEOUT_SECONDS = 15
internal const val MIN_INDEXER_TIMEOUT_SECONDS = 3
internal const val MAX_INDEXER_TIMEOUT_SECONDS = 120
internal const val MIN_SIZE_CAP_GB = 1
internal const val MAX_SIZE_CAP_GB = 500
internal const val MIN_AGE_CAP_DAYS = 1
internal const val MAX_AGE_CAP_DAYS = 5000
internal const val MIN_BLOCK_QUOTA_GB = 1
internal const val MAX_BLOCK_QUOTA_GB = 100_000
internal const val MAX_USER_AGENT_LENGTH = 256

internal const val KEY_TMDB_READ_TOKEN = "TMDB_READ_TOKEN"
internal const val KEY_OMDB_API_KEY = "OMDB_API_KEY"
internal const val KEY_NZBCAST_LANGUAGE = "NZBCAST_LANGUAGE"
internal const val KEY_NZBCAST_SUBTITLE_LANGUAGE = "NZBCAST_SUBTITLE_LANGUAGE"
internal const val KEY_NZBCAST_SUBTITLES = "NZBCAST_SUBTITLES"
internal const val KEY_NZBCAST_PREFER_HEARING_IMPAIRED = "NZBCAST_PREFER_HEARING_IMPAIRED"
internal const val KEY_NZBCAST_MAX_QUALITY = "NZBCAST_MAX_QUALITY"
internal const val KEY_NZBCAST_HDR_PREFERENCE = "NZBCAST_HDR_PREFERENCE"
internal const val KEY_NZBCAST_REMUX_PREFERENCE = "NZBCAST_REMUX_PREFERENCE"
internal const val KEY_NZBCAST_CODEC_PREFERENCE = "NZBCAST_CODEC_PREFERENCE"
internal const val KEY_NZBCAST_MAX_SIZE_GB = "NZBCAST_MAX_SIZE_GB"
internal const val KEY_NZBCAST_MAX_AGE_DAYS = "NZBCAST_MAX_AGE_DAYS"
internal const val KEY_NZBCAST_PREFERRED_GROUPS = "NZBCAST_PREFERRED_GROUPS"
internal const val KEY_NZBCAST_BLOCKED_GROUPS = "NZBCAST_BLOCKED_GROUPS"
internal const val KEY_NZBCAST_PREWARM_NEXT_EPISODE = "NZBCAST_PREWARM_NEXT_EPISODE"
internal const val KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY = "NZBCAST_NEXT_EPISODE_AUTO_PLAY"
internal const val KEY_NZBCAST_HIDE_PLAYED_IN_LATEST = "NZBCAST_HIDE_PLAYED_IN_LATEST"
internal const val KEY_NZBCAST_REMEMBER_AUDIO_SELECTIONS = "NZBCAST_REMEMBER_AUDIO_SELECTIONS"
internal const val KEY_NZBCAST_REMEMBER_SUBTITLE_SELECTIONS = "NZBCAST_REMEMBER_SUBTITLE_SELECTIONS"
internal const val KEY_NZBCAST_CLAMP_RELEASE_GROUPS = "NZBCAST_CLAMP_RELEASE_GROUPS"
internal const val KEY_NZBCAST_PLAYABILITY_CHECK = "NZBCAST_PLAYABILITY_CHECK"
internal const val KEY_NZBCAST_EXTERNAL_SEGMENTS = "NZBCAST_EXTERNAL_SEGMENTS"
internal const val KEY_NZBCAST_FALLBACK_OUTRO = "NZBCAST_FALLBACK_OUTRO"
internal const val KEY_NZBCAST_LOG_REQUESTS = "NZBCAST_LOG_REQUESTS"
internal const val KEY_NZBCAST_REGION = "NZBCAST_REGION"
internal const val KEY_NZBCAST_TRENDING_SOURCES = "NZBCAST_TRENDING_SOURCES"
internal const val KEY_NZBCAST_ANIME_LIBRARY = "NZBCAST_ANIME_LIBRARY"
internal const val KEY_NZBCAST_SEASONAL_ANIME = "NZBCAST_SEASONAL_ANIME"
internal const val KEY_NZBCAST_MATCH_ARTWORK_LANGUAGE = "NZBCAST_MATCH_ARTWORK_LANGUAGE"
internal const val KEY_NZBCAST_SERVER_NAME = "NZBCAST_SERVER_NAME"
internal const val KEY_USENET_HOST = "USENET_HOST"
internal const val KEY_USENET_PORT = "USENET_PORT"
internal const val KEY_USENET_TLS = "USENET_TLS"
internal const val KEY_USENET_USER = "USENET_USER"
internal const val KEY_USENET_PASS = "USENET_PASS"
internal const val KEY_USENET_CONNECTIONS = "USENET_CONNECTIONS"
internal const val KEY_NZBCAST_PASSWORD = "NZBCAST_PASSWORD"
internal const val KEY_NZBCAST_PASSWORD_CONFIRM = "NZBCAST_PASSWORD_CONFIRM"
internal const val KEY_NZBCAST_HOSTNAMES = "NZBCAST_HOSTNAMES"
internal const val KEY_NZBCAST_INDEXER_QUERY_USER_AGENT = "NZBCAST_INDEXER_QUERY_USER_AGENT"
internal const val KEY_NZBCAST_INDEXER_GRAB_USER_AGENT = "NZBCAST_INDEXER_GRAB_USER_AGENT"
internal const val KEY_NZBCAST_METADATA_USER_AGENT = "NZBCAST_METADATA_USER_AGENT"
internal const val KEY_NZBCAST_SEGMENTS_USER_AGENT = "NZBCAST_SEGMENTS_USER_AGENT"

internal fun indexerPrefix(slot: Int): String =
    if (slot == 1) INDEXER_PREFIX else "$INDEXER_PREFIX${slot}_"

internal fun indexerKey(
    slot: Int,
    suffix: String,
): String = "${indexerPrefix(slot)}$suffix"

internal fun blockPrefix(slot: Int): String =
    "$BLOCK_PREFIX${slot}_"

internal fun blockKey(
    slot: Int,
    suffix: String,
): String = "${blockPrefix(slot)}$suffix"

internal fun String.clearKey(): String =
    "$CLEAR_PREFIX$this"
