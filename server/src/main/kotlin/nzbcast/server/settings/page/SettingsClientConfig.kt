package nzbcast.server.settings.page

import kotlinx.serialization.Serializable

/** Serialized configuration passed to settings.js so the script stays free of Kotlin string interpolation. */
@Serializable
internal data class SettingsClientConfig(
    val indexersErrorField: String,
    val plainNntpPort: String,
    val flagTrue: String,
    val hiddenPartSuffix: String,
    val secretSetPlaceholder: String,
    val secretUnsetPlaceholder: String,
    val bootIdHeader: String,
    val savedQueryParam: String,
    val prefixes: Prefixes,
    val suffixes: Suffixes,
    val indexerParts: List<String>,
    val blockParts: List<String>,
    val limits: Limits,
    val endpoints: Endpoints,
    val testKinds: TestKinds,
    val fields: Fields,
) {
    @Serializable
    data class Prefixes(
        val indexer: String,
        val block: String,
        val clear: String,
    )

    @Serializable
    data class Suffixes(
        val sourceSlot: String,
        val name: String,
        val url: String,
        val apiKey: String,
        val timeout: String,
        val queryUserAgent: String,
        val enabled: String,
        val host: String,
        val port: String,
        val tls: String,
        val user: String,
        val pass: String,
        val clearPass: String,
    )

    @Serializable
    data class Limits(
        val minPort: Int,
        val maxPort: Int,
        val minIndexerTimeoutSeconds: Int,
        val maxIndexerTimeoutSeconds: Int,
    )

    @Serializable
    data class Endpoints(
        val testTmdb: String,
        val testOmdb: String,
        val testIndexer: String,
        val testUsenet: String,
        val health: String,
        val resetFailed: String,
        val clearReleaseGroups: String,
        val clearTrackSelections: String,
    )

    @Serializable
    data class TestKinds(
        val tmdb: String,
        val omdb: String,
        val primaryUsenet: String,
        val blockUsenet: String,
    )

    @Serializable
    data class Fields(
        val tmdbReadToken: String,
        val omdbApiKey: String,
        val omdbApiKeyClear: String,
        val usenetHost: String,
        val usenetPort: String,
        val usenetTls: String,
        val usenetUser: String,
        val usenetPass: String,
        val usenetPassClear: String,
        val nzbcastPassword: String,
        val nzbcastPasswordConfirm: String,
        val indexerQueryUserAgent: String,
        val metadataUserAgent: String,
    )
}
