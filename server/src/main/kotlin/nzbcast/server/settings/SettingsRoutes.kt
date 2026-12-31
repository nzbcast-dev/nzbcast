package nzbcast.server.settings

import io.ktor.client.HttpClient
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondRedirect
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nzbcast.server.Settings
import nzbcast.server.resolveIndexerQueryUserAgent
import nzbcast.server.access.refuseCrossSite
import nzbcast.server.blockAccountKey
import nzbcast.server.library.BlockUsageStore
import nzbcast.server.library.FailedReleaseStore
import nzbcast.server.library.LibraryChanges
import nzbcast.server.library.LibraryDatabase
import nzbcast.server.library.PlayabilityStore
import nzbcast.server.library.SeriesReleaseGroup
import nzbcast.server.library.SeriesReleaseGroupStore
import nzbcast.server.library.SeriesTrackSelection
import nzbcast.server.library.SeriesTrackSelectionStore
import nzbcast.server.library.UnavailableStore
import nzbcast.server.logs.LogBuffer
import nzbcast.server.logs.RequestTraceToggle
import nzbcast.server.parseEnabled
import nzbcast.server.parseOptionalIntInRange
import nzbcast.server.parseTimeoutSeconds
import nzbcast.server.playback.BlockUsageSnapshot
import nzbcast.server.playback.BlockUsageTracker
import nzbcast.server.playback.toSnapshot
import nzbcast.server.settings.form.BlockFormRow
import nzbcast.server.settings.form.IndexerFormRow
import nzbcast.server.settings.form.SettingsValidator
import nzbcast.server.settings.page.LogsPanelState
import nzbcast.server.settings.page.MaintenanceState
import nzbcast.server.settings.page.anyBlockQuotaReached
import nzbcast.server.settings.page.formatBlockTelemetrySub
import nzbcast.server.settings.page.formatBlockUsageText
import nzbcast.server.settings.page.settingsPage
import nzbcast.server.sources.IndexerStatus
import org.jetbrains.exposed.v1.jdbc.Database
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteIfExists
import kotlin.io.path.readBytes
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.seconds

private val INDEXER_CHECK_TIMEOUT = 10.seconds
internal const val ROUTE_SETTINGS = "/settings"
internal const val ROUTE_RESET_FAILED = "/settings/reset-failed"
internal const val ROUTE_CLEAR_RELEASE_GROUPS = "/settings/release-groups/clear"
internal const val ROUTE_CLEAR_TRACK_SELECTIONS = "/settings/track-selections/clear"
internal const val ROUTE_RESET_BLOCK_USAGE = "/settings/block-usage/reset"
internal const val ROUTE_BACKUP = "/settings/backup"
internal const val ROUTE_LOGS = "/logs"
internal const val ROUTE_HEALTH = "/health"
internal const val PARAM_TMDB_ID = "tmdbId"
internal const val PARAM_SLOT = "slot"
internal const val QUERY_SAVED = "saved"
private const val BACKUP_FILE_NAME = "nzbcast-library.db"
private const val BACKUP_TEMP_DIR_PREFIX = "nzbcast-backup-"

internal fun settingsSavedRoute(bootId: String): String = "$ROUTE_SETTINGS?$QUERY_SAVED=$bootId"

/**
 * A sectioned web form on the LAN for the server's keys and addresses. Saving validates inputs, rewrites server.env,
 * and calls [restart] so the new values take effect.
 */
class SettingsRoutes(
    private val settings: Settings,
    private val http: Lazy<HttpClient>,
    private val bootId: String,
    private val failedReleases: FailedReleaseStore? = null,
    private val unavailable: UnavailableStore? = null,
    private val playability: PlayabilityStore? = null,
    private val libraryChanges: LibraryChanges? = null,
    private val releaseGroups: SeriesReleaseGroupStore? = null,
    private val trackSelections: SeriesTrackSelectionStore? = null,
    private val database: Database? = null,
    private val logs: LogBuffer? = null,
    private val requestTrace: RequestTraceToggle? = null,
    private val blockUsageTracker: BlockUsageTracker? = null,
    private val blockUsageStore: BlockUsageStore? = null,
    clock: () -> Long = System::currentTimeMillis,
    private val restart: () -> Unit = ::restartSoon,
) {
    private val indexerStatusCache = IndexerStatusCache(
        http = http,
        clock = clock,
    )

    fun mount(route: Route) = with(route) {
        get(ROUTE_SETTINGS) {
            val savedParam = call.request.queryParameters[QUERY_SAVED]
            if (savedParam != null && savedParam != bootId) {
                return@get call.respondRedirect(ROUTE_SETTINGS)
            }

            val savedValues = readEnvironment(settings.environmentFile)
            val savedBanner = savedParam == bootId
            val indexers = SettingsValidator.indexerRowsFromEnvironment(savedValues)
            val blocks = SettingsValidator.blockRowsFromEnvironment(savedValues)
            val statuses = if (savedBanner) {
                emptyMap()
            } else {
                indexerStatuses(
                    indexers = indexers,
                    savedValues = savedValues,
                )
            }
            val blockUsageBySlot = if (savedBanner) {
                emptyMap()
            } else {
                blockUsageForRows(
                    blocks = blocks,
                    savedValues = savedValues,
                )
            }
            val maintenance = maintenanceState(savedValues)
            val phoneSettingsUrl = call.resolvePhoneSettingsUrl()

            call.respondHtml {
                settingsPage(
                    savedValues = savedValues,
                    submittedForm = null,
                    indexers = indexers,
                    blocks = blocks,
                    validation = null,
                    savedBanner = savedBanner,
                    bootId = if (savedBanner) bootId else null,
                    indexerStatuses = statuses,
                    blockUsage = blockUsageBySlot,
                    missing = settings.missing,
                    hasPassword = !settings.password.isNullOrBlank(),
                    configDir = resolvedParent(settings.environmentFile),
                    dataDir = resolvedParent(settings.libraryFile),
                    maintenance = maintenance,
                    logs = logsPanelState(),
                    phoneSettingsUrl = phoneSettingsUrl,
                )
            }
        }

        post(ROUTE_RESET_FAILED) {
            if (call.refuseCrossSite()) return@post

            failedReleases?.clearAll()
            unavailable?.clearAll()
            playability?.clearHidden()
            libraryChanges?.emit()

            call.respond(
                ResetFailedResult(
                    failedCount = failedReleaseCount(),
                    unavailableCount = unavailableTitleCount(),
                    hiddenPlayabilityCount = hiddenPlayabilityCount(),
                ),
            )
        }

        post(ROUTE_CLEAR_RELEASE_GROUPS) {
            if (call.refuseCrossSite()) return@post

            call.clearSeries(
                clearOne = { tmdbId -> releaseGroups?.clear(tmdbId) },
                clearAll = { releaseGroups?.clearAll() },
            )
        }

        post(ROUTE_CLEAR_TRACK_SELECTIONS) {
            if (call.refuseCrossSite()) return@post

            call.clearSeries(
                clearOne = { tmdbId -> trackSelections?.clear(tmdbId) },
                clearAll = { trackSelections?.clearAll() },
            )
        }

        post(ROUTE_RESET_BLOCK_USAGE) {
            if (call.refuseCrossSite()) return@post

            val slot = call.request.queryParameters[PARAM_SLOT]
                ?.toIntOrNull()
                ?.takeIf { it >= 1 }
                ?: return@post call.respond(
                    status = HttpStatusCode.BadRequest,
                    message = "Invalid block slot",
                )

            val savedValues = readEnvironment(settings.environmentFile)
            val accountKey = savedBlockAccountKey(
                slot = slot,
                savedValues = savedValues,
            ) ?: return@post call.respond(
                status = HttpStatusCode.NotFound,
                message = "Block account not found",
            )

            if (blockUsageTracker != null) {
                blockUsageTracker.reset(accountKey)
            } else {
                blockUsageStore?.reset(accountKey)
            }

            call.respond(
                resetBlockUsageResult(
                    slot = slot,
                    savedValues = savedValues,
                ),
            )
        }

        get(ROUTE_BACKUP) {
            val libraryDatabase = database ?: return@get call.respond(
                status = HttpStatusCode.ServiceUnavailable,
                message = "Library database is not available",
            )

            val tempDir = withContext(Dispatchers.IO) { createTempDirectory(BACKUP_TEMP_DIR_PREFIX) }
            val backupFile = tempDir.resolve(BACKUP_FILE_NAME)
            val bytes = try {
                LibraryDatabase.backupTo(
                    database = libraryDatabase,
                    destination = backupFile,
                )
                withContext(Dispatchers.IO) { backupFile.readBytes() }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) {
                    backupFile.deleteIfExists()
                    tempDir.deleteIfExists()
                }
            }

            call.response.header(
                name = HttpHeaders.ContentDisposition,
                value = ContentDisposition.Attachment.withParameter(
                    key = ContentDisposition.Parameters.FileName,
                    value = BACKUP_FILE_NAME,
                ).toString(),
            )
            call.respondBytes(
                bytes = bytes,
                contentType = ContentType.Application.OctetStream,
            )
        }

        post(ROUTE_SETTINGS) {
            if (call.refuseCrossSite()) return@post

            val savedValues = readEnvironment(settings.environmentFile)
            val form = call.receiveParameters()
            val validation = SettingsValidator.validate(
                form = form,
                saved = savedValues,
            )
            if (!validation.isValid) {
                val maintenance = maintenanceState(savedValues)
                val phoneSettingsUrl = call.resolvePhoneSettingsUrl()
                val blockUsageBySlot = blockUsageForRows(
                    blocks = validation.blocks,
                    savedValues = savedValues,
                )
                return@post call.respondHtml(HttpStatusCode.BadRequest) {
                    settingsPage(
                        savedValues = savedValues,
                        submittedForm = form,
                        indexers = validation.indexers,
                        blocks = validation.blocks,
                        validation = validation,
                        savedBanner = false,
                        indexerStatuses = emptyMap(),
                        blockUsage = blockUsageBySlot,
                        missing = settings.missing,
                        hasPassword = !settings.password.isNullOrBlank(),
                        configDir = resolvedParent(settings.environmentFile),
                        dataDir = resolvedParent(settings.libraryFile),
                        maintenance = maintenance,
                        logs = logsPanelState(),
                        phoneSettingsUrl = phoneSettingsUrl,
                    )
                }
            }

            val updated = SettingsValidator.applySettingsForm(
                form = form,
                saved = savedValues,
            )
            writeEnvironment(
                file = settings.environmentFile,
                values = updated,
                removed = savedValues.keys - updated.keys,
            )
            restart()
            call.respondRedirect(settingsSavedRoute(bootId))
        }
    }

    private suspend fun ApplicationCall.resolvePhoneSettingsUrl(): String? {
        val requestHost = request.headers[HttpHeaders.Host]
        val scheme = resolveRequestScheme(
            forwardedProto = request.headers[HttpHeaders.XForwardedProto],
            localScheme = request.local.scheme,
        )

        return withContext(Dispatchers.IO) {
            resolvePhoneSettingsUrl(
                requestHost = requestHost,
                scheme = scheme,
                configuredHostNames = settings.hostNames,
                inContainer = isRunningInContainer(),
            )
        }
    }

    private fun logsPanelState(): LogsPanelState? = logs?.let { buffer ->
        LogsPanelState(
            lines = buffer.after(-1),
            maxLines = buffer.capacity,
            requestLoggingEnabled = requestTrace?.enabled == true,
        )
    }

    // The track memory flags follow server.env, since a client can change them without a restart.
    private suspend fun maintenanceState(savedValues: Map<String, String>): MaintenanceState = MaintenanceState(
        failedReleaseCount = failedReleaseCount(),
        unavailableTitleCount = unavailableTitleCount(),
        hiddenPlayabilityCount = hiddenPlayabilityCount(),
        releaseGroups = releaseGroupLocks(),
        clampReleaseGroups = settings.clampReleaseGroups,
        trackSelections = rememberedTrackSelections(),
        rememberAudioSelections = savedValues[KEY_NZBCAST_REMEMBER_AUDIO_SELECTIONS].parseEnabled(),
        rememberSubtitleSelections = savedValues[KEY_NZBCAST_REMEMBER_SUBTITLE_SELECTIONS].parseEnabled(),
        canDownloadBackup = database != null,
        failureTtlDays = settings.tuning.failureTtlDays,
    )

    private suspend fun failedReleaseCount(): Long = failedReleases?.count() ?: 0L

    private suspend fun unavailableTitleCount(): Long = unavailable?.count() ?: 0L

    private suspend fun hiddenPlayabilityCount(): Long = playability?.countHidden() ?: 0L

    private suspend fun releaseGroupLocks(): List<SeriesReleaseGroup> = releaseGroups?.listAll().orEmpty()

    private suspend fun rememberedTrackSelections(): List<SeriesTrackSelection> = trackSelections?.listAll().orEmpty()

    /** Checks every enabled indexer with a saved URL and API key in parallel, reusing recent results. */
    private suspend fun indexerStatuses(
        indexers: List<IndexerFormRow>,
        savedValues: Map<String, String>,
    ): Map<Int, IndexerStatus> = coroutineScope {
        indexers.mapNotNull { row ->
            if (!row.enabled) return@mapNotNull null

            val url = row.url.trim()
            val apiKey = row.sourceSlot?.let { source ->
                savedValues[
                    indexerKey(
                        slot = source,
                        suffix = SUFFIX_API_KEY,
                    ),
                ]
            }?.trim()
            if (url.isEmpty() || apiKey.isNullOrEmpty()) return@mapNotNull null

            val timeout = minOf(
                row.timeout.parseTimeoutSeconds().seconds,
                INDEXER_CHECK_TIMEOUT,
            )
            val queryUserAgent = resolveIndexerQueryUserAgent(
                override = row.queryUserAgent,
                saved = savedValues,
            )
            async {
                val status = indexerStatusCache.status(
                    url = url,
                    apiKey = apiKey,
                    timeout = timeout,
                    queryUserAgent = queryUserAgent,
                )
                row.slot to status
            }
        }.awaitAll().toMap()
    }

    private suspend fun resetBlockUsageResult(
        slot: Int,
        savedValues: Map<String, String>,
    ): ResetBlockUsageResult {
        val blocks = SettingsValidator.blockRowsFromEnvironment(savedValues)
        val updatedUsage = blockUsageForRows(
            blocks = blocks,
            savedValues = savedValues,
        )
        val quotaGb = savedBlockQuotaGb(
            slot = slot,
            savedValues = savedValues,
        )
        val resetSnapshot = updatedUsage[slot] ?: BlockUsageSnapshot(
            articles = 0L,
            bytes = 0L,
            quotaGb = quotaGb,
        )
        val hasBlockAtQuota = anyBlockQuotaReached(
            blocks = blocks,
            blockUsage = updatedUsage,
        )

        return ResetBlockUsageResult(
            usageText = formatBlockUsageText(resetSnapshot),
            telemetrySub = formatBlockTelemetrySub(
                blocks = blocks,
                blockUsage = updatedUsage,
            ),
            anyQuotaReached = hasBlockAtQuota,
        )
    }

    private suspend fun usageByAccountKey(): Map<String, BlockUsageSnapshot>? = when {
        blockUsageTracker != null -> blockUsageTracker.usageByAccountKey()
        blockUsageStore != null -> blockUsageStore.all().mapValues { [_, totals] -> totals.toSnapshot() }
        else -> null
    }

    private suspend fun blockUsageForRows(
        blocks: List<BlockFormRow>,
        savedValues: Map<String, String>,
    ): Map<Int, BlockUsageSnapshot> {
        val usageByKey = usageByAccountKey() ?: return emptyMap()

        return blocks.mapNotNull { (val slot, val sourceSlot) ->
            if (sourceSlot == null) return@mapNotNull null

            val accountKey = savedBlockAccountKey(
                slot = sourceSlot,
                savedValues = savedValues,
            ) ?: return@mapNotNull null

            val quotaGb = savedBlockQuotaGb(
                slot = sourceSlot,
                savedValues = savedValues,
            )
            val usage = usageByKey[accountKey]

            slot to BlockUsageSnapshot(
                articles = usage?.articles ?: 0L,
                bytes = usage?.bytes ?: 0L,
                quotaGb = quotaGb,
            )
        }.toMap()
    }
}

/** Clears the one series the request names, or every series when it names none. */
private suspend fun ApplicationCall.clearSeries(
    clearOne: suspend (tmdbId: Int) -> Unit,
    clearAll: suspend () -> Unit,
) {
    val rawTmdbId = request.queryParameters[PARAM_TMDB_ID]
    if (rawTmdbId == null) {
        clearAll()
        return respond(HttpStatusCode.NoContent)
    }

    val tmdbId = rawTmdbId.toIntOrNull()
        ?: return respond(
            status = HttpStatusCode.BadRequest,
            message = "Invalid TMDB id",
        )
    clearOne(tmdbId)
    respond(HttpStatusCode.NoContent)
}

private fun Map<String, String>.blockValue(
    slot: Int,
    suffix: String,
): String? = this[
    blockKey(
        slot = slot,
        suffix = suffix,
    ),
]

private fun savedBlockQuotaGb(
    slot: Int,
    savedValues: Map<String, String>,
): Int? = savedValues
    .blockValue(
        slot = slot,
        suffix = SUFFIX_QUOTA_GB,
    )
    .parseOptionalIntInRange(MIN_BLOCK_QUOTA_GB..MAX_BLOCK_QUOTA_GB)

private fun savedBlockAccountKey(
    slot: Int,
    savedValues: Map<String, String>,
): String? {
    val host = savedValues
        .blockValue(
            slot = slot,
            suffix = SUFFIX_HOST,
        )
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: return null

    val port = savedValues
        .blockValue(
            slot = slot,
            suffix = SUFFIX_PORT,
        )
        ?.trim()
        ?.toIntOrNull()
        ?: DEFAULT_USENET_PORT
    val username = savedValues
        .blockValue(
            slot = slot,
            suffix = SUFFIX_USER,
        )
        ?.takeIf { it.isNotBlank() }

    return blockAccountKey(
        host = host,
        port = port,
        username = username,
    )
}

private fun resolvedParent(file: Path): String =
    file.toAbsolutePath().normalize().parent?.toString().orEmpty()

/** Exits a moment after the response leaves; fallback when no in-process reload callback is wired. */
internal fun restartSoon() {
    CoroutineScope(Dispatchers.Default).launch {
        delay(1.seconds)
        exitProcess(0)
    }
}
