package nzbcast.server.settings.testing

import io.github.carterhudson.usenet.DEFAULT_PROBE_TIMEOUT
import io.github.carterhudson.usenet.NntpProbeFailure
import io.github.carterhudson.usenet.NntpProbeResult
import io.github.carterhudson.usenet.NntpServer
import io.github.carterhudson.usenet.probe
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import nzbcast.server.logs.redactedMessage
import nzbcast.server.settings.MAX_PORT
import nzbcast.server.settings.MIN_PORT
import nzbcast.server.settings.clean
import nzbcast.server.settings.form.isValidHostOrIp
import nzbcast.server.settings.hasLineBreak
import nzbcast.server.settings.sanitizeSecrets
import kotlin.time.Duration

/** Probes an NNTP server via `usenet-core` and maps the result to a sanitized [TestResult]. */
class UsenetNntpProbe(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val timeout: Duration = DEFAULT_PROBE_TIMEOUT,
) : NntpProbe {
    override suspend fun test(
        host: String,
        port: Int,
        tls: Boolean,
        username: String?,
        password: String?,
    ): TestResult {
        val trimmedHost = host.trim()
        if (trimmedHost.isEmpty() || !trimmedHost.isValidHostOrIp()) {
            return TestResult.failed(message = "Enter a valid hostname or IP without a port or scheme.")
        }
        if (port !in MIN_PORT..MAX_PORT) {
            return TestResult.failed(message = "Port must be a whole number from $MIN_PORT to $MAX_PORT.")
        }
        if (username.hasLineBreak() || password.hasLineBreak()) {
            return TestResult.failed(message = "Username and password must not contain line breaks.")
        }

        val cleanUsername = username?.clean()?.takeIf { it.isNotEmpty() }
        val cleanPassword = password?.clean()?.takeIf { it.isNotEmpty() }

        val result = NntpServer(
            host = trimmedHost,
            port = port,
            tls = tls,
            username = cleanUsername,
            password = cleanPassword,
        ).probe(
            timeout = timeout,
            ioDispatcher = ioDispatcher,
        )

        return result.toTestResult(
            host = trimmedHost,
            port = port,
            password = cleanPassword,
        )
    }
}

internal fun NntpProbeResult.toTestResult(
    host: String,
    port: Int,
    password: String?,
): TestResult {
    val latencyMilliseconds = latency?.inWholeMilliseconds
    return when (this) {
        is NntpProbeResult.Connected -> {
            val mode = if (tls) MODE_TLS else MODE_PLAIN
            val summary = if (authenticated) {
                "Connected ($mode) and authenticated."
            } else {
                "Connected ($mode)."
            }
            TestResult.passed(
                message = summary,
                latencyMilliseconds = latencyMilliseconds,
            )
        }
        is NntpProbeResult.Failed -> TestResult.failed(
            message = reason.toMessage(
                host = host,
                port = port,
                password = password,
            ),
            latencyMilliseconds = latencyMilliseconds,
        )
    }
}

private fun NntpProbeFailure.toMessage(
    host: String,
    port: Int,
    password: String?,
): String = when (this) {
    is NntpProbeFailure.InvalidInput -> message
    NntpProbeFailure.TimedOut -> "Timed out connecting to $host:$port."
    is NntpProbeFailure.TlsFailed ->
        "TLS handshake failed: ${cause.redactedMessage().sanitizeSecrets(password)}"
    is NntpProbeFailure.ConnectionFailed ->
        "Connection failed: ${cause.redactedMessage().sanitizeSecrets(password)}"
    is NntpProbeFailure.ConnectionClosed -> when (stage) {
        NntpProbeFailure.Stage.GREETING ->
            "NNTP server closed the connection before sending a greeting."
        NntpProbeFailure.Stage.AUTHENTICATION ->
            "NNTP server closed the connection during authentication."
        NntpProbeFailure.Stage.PASSWORD ->
            "NNTP server closed the connection during password check."
    }
    is NntpProbeFailure.UnexpectedGreeting ->
        "Unexpected NNTP greeting: ${reply.sanitizeSecrets(password)}"
    NntpProbeFailure.PasswordRequired ->
        "Server requested a password, but none was provided."
    is NntpProbeFailure.AuthenticationFailed ->
        "NNTP authentication failed: ${reply.sanitizeSecrets(password)}"
}

private const val MODE_TLS = "TLS"
private const val MODE_PLAIN = "plain"
