package nzbcast.server.settings

import io.ktor.client.HttpClient
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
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
import nzbcast.server.access.refuseCrossSite
import nzbcast.server.library.FailedReleaseStore
import nzbcast.server.library.LibraryChanges
import nzbcast.server.library.LibraryDatabase
import nzbcast.server.library.PlayabilityStore
import nzbcast.server.library.SeriesReleaseGroup
import nzbcast.server.library.SeriesReleaseGroupStore
import nzbcast.server.library.UnavailableStore
import nzbcast.server.logs.LogBuffer
import nzbcast.server.logs.RequestTraceToggle
import nzbcast.server.parseTimeoutSeconds
import nzbcast.server.settings.form.BlockFormRow
import nzbcast.server.settings.form.IndexerFormRow
import nzbcast.server.settings.form.SettingsValidator
import nzbcast.server.settings.page.FLAG_TRUE
import nzbcast.server.settings.page.LogsPanelState
import nzbcast.server.settings.page.MaintenanceState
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
internal const val ROUTE_SETTINGS_SAVED = "/settings?saved=1"
internal const val ROUTE_RESET_FAILED = "/settings/reset-failed"
internal const val ROUTE_CLEAR_RELEASE_GROUPS = "/settings/release-groups/clear"
internal const val ROUTE_BACKUP = "/settings/backup"
internal const val ROUTE_LOGS = "/logs"
internal const val ROUTE_HEALTH = "/health"
internal const val PARAM_TMDB_ID = "tmdbId"
private const val QUERY_SAVED = "saved"
private const val BACKUP_FILE_NAME = "nzbcast-library.db"
private const val BACKUP_TEMP_DIR_PREFIX = "nzbcast-backup-"

/**
 * A sectioned web form on the LAN for the server's keys and addresses. Saving validates inputs, rewrites server.env,
 * and calls [restart] so the new values take effect.
 */
class SettingsRoutes(
    private val settings: Settings,
    private val http: Lazy<HttpClient>,
    private val failedReleases: FailedReleaseStore? = null,
    private val unavailable: UnavailableStore? = null,
    private val playability: PlayabilityStore? = null,
    private val libraryChanges: LibraryChanges? = null,
    private val releaseGroups: SeriesReleaseGroupStore? = null,
    private val database: Database? = null,
    private val logs: LogBuffer? = null,
    private val requestTrace: RequestTraceToggle? = null,
    private val blockArticles: () -> Map<Int, Long> = { emptyMap() },
    clock: () -> Long = System::currentTimeMillis,
    private val restart: () -> Unit = ::restartSoon,
) {
    private val indexerStatusCache = IndexerStatusCache(
        http = http,
        clock = clock,
    )

    fun mount(route: Route) = with(route) {
        get(ROUTE_SETTINGS) {
            val savedValues = readEnvironment(settings.environmentFile)
            val savedBanner = call.request.queryParameters[QUERY_SAVED] == FLAG_TRUE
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
            val blockArticleCounts = if (savedBanner) {
                emptyMap()
            } else {
                blockArticleCountsForRows(
                    blocks = blocks,
                    articles = blockArticles(),
                )
            }
            val maintenance = maintenanceState()

            call.respondHtml {
                settingsPage(
                    savedValues = savedValues,
                    submittedForm = null,
                    indexers = indexers,
                    blocks = blocks,
                    validation = null,
                    savedBanner = savedBanner,
                    indexerStatuses = statuses,
                    blockArticleCounts = blockArticleCounts,
                    missing = settings.missing,
                    hasPassword = !settings.password.isNullOrBlank(),
                    configDir = resolvedParent(settings.environmentFile),
                    dataDir = resolvedParent(settings.libraryFile),
                    maintenance = maintenance,
                    logs = logsPanelState(),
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

            val rawTmdbId = call.request.queryParameters[PARAM_TMDB_ID]
            if (rawTmdbId != null) {
                val tmdbId = rawTmdbId.toIntOrNull()
                    ?: return@post call.respond(
                        status = HttpStatusCode.BadRequest,
                        message = "Invalid TMDB id",
                    )
                releaseGroups?.clear(tmdbId)
            } else {
                releaseGroups?.clearAll()
            }

            call.respond(HttpStatusCode.NoContent)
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
                val maintenance = maintenanceState()
                val blockArticleCounts = blockArticleCountsForRows(
                    blocks = validation.blocks,
                    articles = blockArticles(),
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
                        blockArticleCounts = blockArticleCounts,
                        missing = settings.missing,
                        hasPassword = !settings.password.isNullOrBlank(),
                        configDir = resolvedParent(settings.environmentFile),
                        dataDir = resolvedParent(settings.libraryFile),
                        maintenance = maintenance,
                        logs = logsPanelState(),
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
            call.respondRedirect(ROUTE_SETTINGS_SAVED)
        }
    }

    private fun logsPanelState(): LogsPanelState? = logs?.let { buffer ->
        LogsPanelState(
            lines = buffer.after(-1),
            maxLines = buffer.capacity,
            requestLoggingEnabled = requestTrace?.enabled == true,
        )
    }

    private suspend fun maintenanceState(): MaintenanceState = MaintenanceState(
        failedReleaseCount = failedReleaseCount(),
        unavailableTitleCount = unavailableTitleCount(),
        hiddenPlayabilityCount = hiddenPlayabilityCount(),
        releaseGroups = releaseGroupLocks(),
        clampReleaseGroups = settings.clampReleaseGroups,
        canDownloadBackup = database != null,
        failureTtlDays = settings.tuning.failureTtlDays,
    )

    private suspend fun failedReleaseCount(): Long = failedReleases?.count() ?: 0L

    private suspend fun unavailableTitleCount(): Long = unavailable?.count() ?: 0L

    private suspend fun hiddenPlayabilityCount(): Long = playability?.countHidden() ?: 0L

    private suspend fun releaseGroupLocks(): List<SeriesReleaseGroup> = releaseGroups?.listAll().orEmpty()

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
            async {
                val status = indexerStatusCache.status(
                    url = url,
                    apiKey = apiKey,
                    timeout = timeout,
                )
                row.slot to status
            }
        }.awaitAll().toMap()
    }
}

private fun blockArticleCountsForRows(
    blocks: List<BlockFormRow>,
    articles: Map<Int, Long>,
): Map<Int, Long> {
    if (articles.isEmpty()) return emptyMap()
    return blocks.mapNotNull { row ->
        val sourceSlot = row.sourceSlot ?: return@mapNotNull null
        val count = articles[sourceSlot] ?: return@mapNotNull null
        row.slot to count
    }.toMap()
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
