package nzbcast.server.logs

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.defaultExceptionStatusCode
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.httpMethod
import io.ktor.server.request.uri
import io.ktor.server.response.respond
import io.ktor.util.cio.ChannelWriteException
import io.ktor.utils.io.ClosedByteChannelException
import io.ktor.utils.io.ClosedWriteChannelException
import kotlinx.coroutines.CancellationException
import nzbcast.api.redactUri
import java.util.Collections
import java.util.IdentityHashMap

private val logger = KotlinLogging.logger {}

/** Logs each request that fails on the server's side, with its stack trace. */
fun Application.reportFailures() {
    install(StatusPages) {
        exception<Throwable> { call, cause ->
            // A request ended by its client or by the server stopping, as a long poll is: nothing went wrong.
            if (cause is CancellationException) throw cause
            // A streaming client closing its socket after the response starts is normal, not a server fault.
            if (call.response.isCommitted && cause.isClientDisconnect()) return@exception
            // Ktor's own answers stay, such as 400 for a body that does not parse; only server faults are logged.
            val status = defaultExceptionStatusCode(cause) ?: HttpStatusCode.InternalServerError
            if (status == HttpStatusCode.InternalServerError) {
                logger.error(cause) { "${call.request.httpMethod.value} ${redactUri(call.request.uri)} failed" }
            }
            // A stream may already be under way, with its status sent.
            if (!call.response.isCommitted) call.respond(status, status.description)
        }
    }
}

/** True when [this] or any cause in its chain is a Ktor channel-close exception from a disconnected client. */
internal fun Throwable.isClientDisconnect(): Boolean {
    val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    var current: Throwable? = this
    while (current != null && visited.add(current)) {
        if (current is ChannelWriteException ||
            current is ClosedWriteChannelException ||
            current is ClosedByteChannelException
        ) {
            return true
        }
        current = current.cause
    }
    return false
}
