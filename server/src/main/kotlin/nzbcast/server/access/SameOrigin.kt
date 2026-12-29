package nzbcast.server.access

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond

private const val CROSS_SITE_REFUSED_MESSAGE = "Cross-site request refused"

/** False when a page on another site posted this from a browser on the LAN; only our own pages may. */
internal fun ApplicationCall.isSameOrigin(): Boolean {
    val origin = request.headers[HttpHeaders.Origin] ?: return true
    return origin.substringAfter("://") == request.headers[HttpHeaders.Host]
}

/** Responds with 403 and returns true when this call came from another site; returns false when allowed. */
internal suspend fun ApplicationCall.refuseCrossSite(): Boolean {
    if (isSameOrigin()) return false

    respond(
        status = HttpStatusCode.Forbidden,
        message = CROSS_SITE_REFUSED_MESSAGE,
    )
    return true
}
