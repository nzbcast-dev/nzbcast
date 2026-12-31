package nzbcast.server.settings.testing

import io.ktor.client.HttpClient
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import nzbcast.server.UserAgentSettings
import nzbcast.server.catalog.ConnectionCheck
import nzbcast.server.catalog.ConnectionCheckFailed
import nzbcast.server.catalog.ConnectionCheckOk
import nzbcast.server.catalog.omdb.OmdbClient
import nzbcast.server.catalog.tmdb.TmdbClient
import nzbcast.server.parseUserAgent
import nzbcast.server.resolveIndexerQueryUserAgent
import nzbcast.server.settings.DEFAULT_USENET_PORT
import nzbcast.server.settings.KEY_OMDB_API_KEY
import nzbcast.server.settings.KEY_TMDB_READ_TOKEN
import nzbcast.server.settings.KEY_USENET_HOST
import nzbcast.server.settings.KEY_USENET_PASS
import nzbcast.server.settings.LABEL_INDEXER_QUERY_USER_AGENT
import nzbcast.server.settings.MAX_INDEXER_TIMEOUT_SECONDS
import nzbcast.server.settings.MAX_PORT
import nzbcast.server.settings.MIN_INDEXER_TIMEOUT_SECONDS
import nzbcast.server.settings.MIN_PORT
import nzbcast.server.settings.PLAIN_NNTP_PORT
import nzbcast.server.settings.SUFFIX_API_KEY
import nzbcast.server.settings.SUFFIX_HOST
import nzbcast.server.settings.SUFFIX_PASS
import nzbcast.server.settings.SUFFIX_QUERY_USER_AGENT
import nzbcast.server.settings.SUFFIX_URL
import nzbcast.server.settings.UserAgentSetting
import nzbcast.server.settings.blockKey
import nzbcast.server.settings.clean
import nzbcast.server.settings.form.isValidHostOrIp
import nzbcast.server.settings.form.isValidHttpUrl
import nzbcast.server.settings.hasLineBreak
import nzbcast.server.settings.indexerKey
import nzbcast.server.settings.resolveTargetBoundSecret
import nzbcast.server.settings.sanitizeSecrets
import nzbcast.server.sources.NewznabClient
import nzbcast.server.sources.IndexerStatus
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val NANOS_PER_MILLISECOND = 1_000_000L
private const val DEFAULT_INDEXER_TEST_TIMEOUT_SECONDS = 10
private const val MAX_INDEXER_TEST_TIMEOUT_SECONDS = 15
private val INDEXER_TIMEOUT_BUFFER = 250.milliseconds
internal const val MAX_TEST_DETAIL_LENGTH = 500

internal fun Long.elapsedMilliseconds(): Long =
    (System.nanoTime() - this) / NANOS_PER_MILLISECOND

internal suspend fun handleTmdbTest(
    request: TmdbTestRequest,
    saved: Map<String, String>,
    http: HttpClient,
    timeout: Duration = TmdbClient.VERIFY_TIMEOUT,
): Pair<HttpStatusCode, TestResult> {
    if (request.token.hasLineBreak()) {
        return badTestRequest("TMDB token must not contain line breaks.")
    }
    UserAgentSettings.validationError(
        rawValue = request.userAgent,
        label = UserAgentSetting.METADATA.label,
    )?.let { return badTestRequest(it) }

    val resolved = resolveSavedSecret(
        typed = request.token,
        useSaved = request.useSaved,
        savedValue = saved[KEY_TMDB_READ_TOKEN],
    ) ?: return badTestRequest("Enter a TMDB read access token first.")
    val userAgent = resolveMetadataTestUserAgent(
        requested = request.userAgent,
        saved = saved,
    )

    val startNanos = System.nanoTime()
    val check = TmdbClient.verify(
        http = http,
        readToken = resolved,
        userAgent = userAgent,
        timeout = timeout,
    )
    return okCheckResult(
        check = check,
        secret = resolved,
        latencyMilliseconds = startNanos.elapsedMilliseconds(),
    )
}

internal suspend fun handleOmdbTest(
    request: OmdbTestRequest,
    saved: Map<String, String>,
    http: HttpClient,
    timeout: Duration = OmdbClient.VERIFY_TIMEOUT,
): Pair<HttpStatusCode, TestResult> {
    if (request.apiKey.hasLineBreak()) {
        return badTestRequest("OMDb API key must not contain line breaks.")
    }
    UserAgentSettings.validationError(
        rawValue = request.userAgent,
        label = UserAgentSetting.METADATA.label,
    )?.let { return badTestRequest(it) }

    val resolved = resolveSavedSecret(
        typed = request.apiKey,
        useSaved = request.useSaved,
        savedValue = saved[KEY_OMDB_API_KEY],
    ) ?: return badTestRequest("Enter an OMDb API key first.")
    val userAgent = resolveMetadataTestUserAgent(
        requested = request.userAgent,
        saved = saved,
    )

    val startNanos = System.nanoTime()
    val check = OmdbClient.verify(
        apiKey = resolved,
        http = http,
        userAgent = userAgent,
        timeout = timeout,
    )
    return okCheckResult(
        check = check,
        secret = resolved,
        latencyMilliseconds = startNanos.elapsedMilliseconds(),
    )
}

internal suspend fun handleIndexerTest(
    request: IndexerTestRequest,
    saved: Map<String, String>,
    http: HttpClient,
): Pair<HttpStatusCode, TestResult> {
    if (request.url.hasLineBreak() || request.apiKey.hasLineBreak()) {
        return badTestRequest("Indexer URL and API key must not contain line breaks.")
    }
    UserAgentSettings.validationError(
        rawValue = request.queryUserAgent,
        label = LABEL_INDEXER_QUERY_USER_AGENT,
    )?.let { return badTestRequest(it) }

    val trimmedUrl = request.url.trim()
    if (trimmedUrl.isEmpty() || !trimmedUrl.isValidHttpUrl()) {
        return badTestRequest("Enter a valid http:// or https:// URL.")
    }
    val requestedTimeout = request.timeoutSeconds
    if (requestedTimeout != null && requestedTimeout !in MIN_INDEXER_TIMEOUT_SECONDS..MAX_INDEXER_TIMEOUT_SECONDS) {
        return badTestRequest(
            "Timeout must be between ${MIN_INDEXER_TIMEOUT_SECONDS} and ${MAX_INDEXER_TIMEOUT_SECONDS} seconds.",
        )
    }

    val resolvedKey = resolveIndexerKey(
        typedKey = request.apiKey,
        savedSlot = request.savedSlot,
        submittedUrl = trimmedUrl,
        saved = saved,
    ) ?: return badTestRequest("Enter an API key for this indexer URL.")

    val queryUserAgent = resolveIndexerTestQueryUserAgent(
        request = request,
        saved = saved,
    )

    val timeout = (requestedTimeout ?: DEFAULT_INDEXER_TEST_TIMEOUT_SECONDS)
        .coerceAtMost(MAX_INDEXER_TEST_TIMEOUT_SECONDS)
        .seconds
    val startNanos = System.nanoTime()

    return try {
        val status = withContext(http.engine.dispatcher) {
            withTimeout(timeout + INDEXER_TIMEOUT_BUFFER) {
                NewznabClient(
                    http = http,
                    baseUrl = trimmedUrl,
                    apiKey = resolvedKey,
                    timeout = timeout,
                    queryUserAgent = queryUserAgent,
                ).status()
            }
        }
        val latencyMilliseconds = startNanos.elapsedMilliseconds()
        when (status) {
            is IndexerStatus.Working -> {
                val safeName = status.name
                    .sanitizeSecrets(resolvedKey)
                    .take(MAX_TEST_DETAIL_LENGTH)
                okTestResult(
                    TestResult.passed(
                        message = "Connected to $safeName. API key works.",
                        latencyMilliseconds = latencyMilliseconds,
                        detail = safeName.takeIf { it.isNotBlank() },
                    ),
                )
            }
            is IndexerStatus.Failed -> okTestResult(
                TestResult.failed(
                    message = status.reason.sanitizeSecrets(resolvedKey),
                    latencyMilliseconds = latencyMilliseconds,
                ),
            )
        }
    } catch (_: TimeoutCancellationException) {
        currentCoroutineContext().ensureActive()
        okTestResult(
            TestResult.failed(
                message = "Timed out reaching indexer after ${timeout.inWholeSeconds}s.",
                latencyMilliseconds = startNanos.elapsedMilliseconds(),
            ),
        )
    } catch (exception: CancellationException) {
        throw exception
    }
}

internal suspend fun handleUsenetTest(
    request: UsenetTestRequest,
    saved: Map<String, String>,
    nntpProbe: NntpProbe,
): Pair<HttpStatusCode, TestResult> {
    if (request.host.hasLineBreak() || request.username.hasLineBreak() || request.password.hasLineBreak()) {
        return badTestRequest("Host, username, and password must not contain line breaks.")
    }
    val trimmedHost = request.host.trim()
    if (trimmedHost.isEmpty() || !trimmedHost.isValidHostOrIp()) {
        return badTestRequest("Enter a valid hostname or IP without a port or scheme.")
    }
    val resolvedPort = request.port ?: DEFAULT_USENET_PORT
    if (resolvedPort !in MIN_PORT..MAX_PORT) {
        return badTestRequest("Port must be a whole number from ${MIN_PORT} to ${MAX_PORT}.")
    }
    val resolvedTls = request.tls ?: (resolvedPort != PLAIN_NNTP_PORT)
    val cleanUsername = request.username?.clean()?.takeIf { it.isNotEmpty() }
    val resolvedPassword = resolveUsenetPassword(
        request = request,
        submittedHost = trimmedHost,
        saved = saved,
    )

    val result = nntpProbe.test(
        host = trimmedHost,
        port = resolvedPort,
        tls = resolvedTls,
        username = cleanUsername,
        password = resolvedPassword,
    )
    return okTestResult(
        result.copy(
            message = result.message.sanitizeSecrets(resolvedPassword),
            detail = result.detail.sanitizeDetail(resolvedPassword),
        ),
    )
}

private fun okCheckResult(
    check: ConnectionCheck,
    secret: String,
    latencyMilliseconds: Long,
): Pair<HttpStatusCode, TestResult> = when (check) {
    is ConnectionCheckOk -> okTestResult(
        TestResult.passed(
            message = check.message.sanitizeSecrets(secret),
            latencyMilliseconds = latencyMilliseconds,
            detail = check.detail.sanitizeDetail(secret),
        ),
    )
    is ConnectionCheckFailed -> okTestResult(
        TestResult.failed(
            message = check.message.sanitizeSecrets(secret),
            latencyMilliseconds = latencyMilliseconds,
            detail = check.detail.sanitizeDetail(secret),
        ),
    )
}

private fun resolveSavedSecret(
    typed: String?,
    useSaved: Boolean,
    savedValue: String?,
): String? {
    val cleanTyped = typed?.clean()?.takeIf { it.isNotEmpty() }
    if (cleanTyped != null) return cleanTyped
    if (!useSaved) return null
    return savedValue?.clean()?.takeIf { it.isNotEmpty() }
}

private fun resolveIndexerKey(
    typedKey: String?,
    savedSlot: Int?,
    submittedUrl: String,
    saved: Map<String, String>,
): String? {
    val slot = savedSlot?.takeIf { it >= 1 }
    return resolveTargetBoundSecret(
        typed = typedKey,
        submittedTarget = submittedUrl,
        savedTarget = slot?.let {
            saved[
                indexerKey(
                    slot = it,
                    suffix = SUFFIX_URL,
                ),
            ]
        },
        savedSecret = slot?.let {
            saved[
                indexerKey(
                    slot = it,
                    suffix = SUFFIX_API_KEY,
                ),
            ]
        },
    )
}

private fun resolveUsenetPassword(
    request: UsenetTestRequest,
    submittedHost: String,
    saved: Map<String, String>,
): String? {
    val [savedTarget, savedSecret] = when (val savedAccount = request.savedAccount()) {
        is SavedPrimaryUsenetAccount -> saved[KEY_USENET_HOST] to saved[KEY_USENET_PASS]
        is SavedBlockUsenetAccount -> {
            val slot = savedAccount.slot.takeIf { it >= 1 }
            slot?.let {
                saved[
                    blockKey(
                        slot = it,
                        suffix = SUFFIX_HOST,
                    ),
                ]
            } to slot?.let {
                saved[
                    blockKey(
                        slot = it,
                        suffix = SUFFIX_PASS,
                    ),
                ]
            }
        }
        null -> null to null
    }
    return resolveTargetBoundSecret(
        typed = request.password,
        submittedTarget = submittedHost,
        savedTarget = savedTarget,
        savedSecret = savedSecret,
    )
}

private fun String?.sanitizeDetail(vararg secrets: String?): String? = this
    ?.sanitizeSecrets(*secrets)
    ?.trim()
    ?.take(MAX_TEST_DETAIL_LENGTH)
    ?.takeIf { it.isNotEmpty() }

private fun resolveMetadataTestUserAgent(
    requested: String?,
    saved: Map<String, String>,
): String = (requested ?: saved[UserAgentSetting.METADATA.key]).parseUserAgent(UserAgentSetting.METADATA.default)

private fun resolveIndexerTestQueryUserAgent(
    request: IndexerTestRequest,
    saved: Map<String, String>,
): String {
    if (request.queryUserAgent != null) {
        return request.queryUserAgent.parseUserAgent(UserAgentSetting.INDEXER_QUERY.default)
    }

    val savedSlotUserAgent = request.savedSlot?.takeIf { it >= 1 }?.let { slot ->
        saved[
            indexerKey(
                slot = slot,
                suffix = SUFFIX_QUERY_USER_AGENT,
            ),
        ]
    }
    return resolveIndexerQueryUserAgent(
        override = savedSlotUserAgent,
        saved = saved,
    )
}

private fun okTestResult(result: TestResult): Pair<HttpStatusCode, TestResult> =
    HttpStatusCode.OK to result

private fun badTestRequest(message: String): Pair<HttpStatusCode, TestResult> =
    HttpStatusCode.BadRequest to TestResult.failed(message = message)
