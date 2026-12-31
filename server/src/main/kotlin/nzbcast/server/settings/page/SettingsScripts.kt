package nzbcast.server.settings.page

import kotlinx.serialization.json.Json
import nzbcast.server.HEADER_BOOT_ID
import nzbcast.server.settings.BLOCK_PREFIX
import nzbcast.server.settings.CLEAR_PREFIX
import nzbcast.server.settings.INDEXERS_ERROR_FIELD
import nzbcast.server.settings.INDEXER_PREFIX
import nzbcast.server.settings.KEY_NZBCAST_INDEXER_QUERY_USER_AGENT
import nzbcast.server.settings.KEY_NZBCAST_METADATA_USER_AGENT
import nzbcast.server.settings.KEY_NZBCAST_PASSWORD
import nzbcast.server.settings.KEY_NZBCAST_PASSWORD_CONFIRM
import nzbcast.server.settings.KEY_OMDB_API_KEY
import nzbcast.server.settings.KEY_TMDB_READ_TOKEN
import nzbcast.server.settings.KEY_USENET_HOST
import nzbcast.server.settings.KEY_USENET_PASS
import nzbcast.server.settings.KEY_USENET_PORT
import nzbcast.server.settings.KEY_USENET_TLS
import nzbcast.server.settings.KEY_USENET_USER
import nzbcast.server.settings.MAX_INDEXER_TIMEOUT_SECONDS
import nzbcast.server.settings.MAX_PORT
import nzbcast.server.settings.MIN_INDEXER_TIMEOUT_SECONDS
import nzbcast.server.settings.MIN_PORT
import nzbcast.server.settings.PLAIN_NNTP_PORT
import nzbcast.server.settings.QUERY_SAVED
import nzbcast.server.settings.ROUTE_CLEAR_RELEASE_GROUPS
import nzbcast.server.settings.ROUTE_CLEAR_TRACK_SELECTIONS
import nzbcast.server.settings.ROUTE_HEALTH
import nzbcast.server.settings.ROUTE_RESET_FAILED
import nzbcast.server.settings.SUFFIX_API_KEY
import nzbcast.server.settings.SUFFIX_CONNECTIONS
import nzbcast.server.settings.SUFFIX_ENABLED
import nzbcast.server.settings.SUFFIX_GRAB_USER_AGENT
import nzbcast.server.settings.SUFFIX_HOST
import nzbcast.server.settings.SUFFIX_NAME
import nzbcast.server.settings.SUFFIX_PASS
import nzbcast.server.settings.SUFFIX_PORT
import nzbcast.server.settings.SUFFIX_QUERY_USER_AGENT
import nzbcast.server.settings.SUFFIX_QUOTA_GB
import nzbcast.server.settings.SUFFIX_SOURCE_SLOT
import nzbcast.server.settings.SUFFIX_TIMEOUT
import nzbcast.server.settings.SUFFIX_TLS
import nzbcast.server.settings.SUFFIX_URL
import nzbcast.server.settings.SUFFIX_USER
import nzbcast.server.settings.clearKey
import nzbcast.server.settings.testing.PATH_TEST_INDEXER
import nzbcast.server.settings.testing.PATH_TEST_OMDB
import nzbcast.server.settings.testing.PATH_TEST_TMDB
import nzbcast.server.settings.testing.PATH_TEST_USENET
import nzbcast.server.ui.loadTextResource

private const val SETTINGS_SCRIPT_RESOURCE = "settings/settings.js"

/** Vanilla JavaScript for jump-rail navigation, dynamic indexer/block lists, and live connection tests. */
internal val SETTINGS_SCRIPT: String by lazy {
    loadTextResource(SETTINGS_SCRIPT_RESOURCE)
}

/** JSON configuration consumed by [SETTINGS_SCRIPT]. */
internal val SETTINGS_CLIENT_CONFIG_JSON: String by lazy {
    Json.encodeToString(
        serializer = SettingsClientConfig.serializer(),
        value = SettingsClientConfig(
            indexersErrorField = INDEXERS_ERROR_FIELD,
            plainNntpPort = PLAIN_NNTP_PORT.toString(),
            flagTrue = FLAG_TRUE,
            hiddenPartSuffix = SettingsHtml.Doc.HIDDEN_PART_SUFFIX,
            secretSetPlaceholder = SECRET_SET_PLACEHOLDER,
            secretUnsetPlaceholder = SECRET_UNSET_PLACEHOLDER,
            bootIdHeader = HEADER_BOOT_ID,
            savedQueryParam = QUERY_SAVED,
            prefixes = SettingsClientConfig.Prefixes(
                indexer = INDEXER_PREFIX,
                block = BLOCK_PREFIX,
                clear = CLEAR_PREFIX,
            ),
            suffixes = SettingsClientConfig.Suffixes(
                sourceSlot = SUFFIX_SOURCE_SLOT,
                name = SUFFIX_NAME,
                url = SUFFIX_URL,
                apiKey = SUFFIX_API_KEY,
                timeout = SUFFIX_TIMEOUT,
                queryUserAgent = SUFFIX_QUERY_USER_AGENT,
                enabled = SUFFIX_ENABLED,
                host = SUFFIX_HOST,
                port = SUFFIX_PORT,
                tls = SUFFIX_TLS,
                user = SUFFIX_USER,
                pass = SUFFIX_PASS,
                clearPass = PART_CLEAR_PASS,
            ),
            indexerParts = listOf(
                SUFFIX_SOURCE_SLOT,
                SUFFIX_NAME,
                SUFFIX_URL,
                SUFFIX_API_KEY,
                SUFFIX_TIMEOUT,
                SUFFIX_QUERY_USER_AGENT,
                SUFFIX_GRAB_USER_AGENT,
                SUFFIX_ENABLED,
            ),
            blockParts = listOf(
                SUFFIX_SOURCE_SLOT,
                SUFFIX_HOST,
                SUFFIX_PORT,
                SUFFIX_TLS,
                SUFFIX_USER,
                SUFFIX_PASS,
                SUFFIX_CONNECTIONS,
                SUFFIX_QUOTA_GB,
                SUFFIX_ENABLED,
            ),
            limits = SettingsClientConfig.Limits(
                minPort = MIN_PORT,
                maxPort = MAX_PORT,
                minIndexerTimeoutSeconds = MIN_INDEXER_TIMEOUT_SECONDS,
                maxIndexerTimeoutSeconds = MAX_INDEXER_TIMEOUT_SECONDS,
            ),
            endpoints = SettingsClientConfig.Endpoints(
                testTmdb = PATH_TEST_TMDB,
                testOmdb = PATH_TEST_OMDB,
                testIndexer = PATH_TEST_INDEXER,
                testUsenet = PATH_TEST_USENET,
                health = ROUTE_HEALTH,
                resetFailed = ROUTE_RESET_FAILED,
                clearReleaseGroups = ROUTE_CLEAR_RELEASE_GROUPS,
                clearTrackSelections = ROUTE_CLEAR_TRACK_SELECTIONS,
            ),
            testKinds = SettingsClientConfig.TestKinds(
                tmdb = SettingsHtml.Doc.TEST_KIND_TMDB,
                omdb = SettingsHtml.Doc.TEST_KIND_OMDB,
                primaryUsenet = SettingsHtml.Doc.TEST_KIND_PRIMARY_USENET,
                blockUsenet = SettingsHtml.Doc.TEST_KIND_BLOCK_USENET,
            ),
            fields = SettingsClientConfig.Fields(
                tmdbReadToken = KEY_TMDB_READ_TOKEN,
                omdbApiKey = KEY_OMDB_API_KEY,
                omdbApiKeyClear = KEY_OMDB_API_KEY.clearKey(),
                usenetHost = KEY_USENET_HOST,
                usenetPort = KEY_USENET_PORT,
                usenetTls = KEY_USENET_TLS,
                usenetUser = KEY_USENET_USER,
                usenetPass = KEY_USENET_PASS,
                usenetPassClear = KEY_USENET_PASS.clearKey(),
                nzbcastPassword = KEY_NZBCAST_PASSWORD,
                nzbcastPasswordConfirm = KEY_NZBCAST_PASSWORD_CONFIRM,
                indexerQueryUserAgent = KEY_NZBCAST_INDEXER_QUERY_USER_AGENT,
                metadataUserAgent = KEY_NZBCAST_METADATA_USER_AGENT,
            ),
        ),
    )
}
