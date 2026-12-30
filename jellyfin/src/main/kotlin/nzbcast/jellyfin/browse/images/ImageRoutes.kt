package nzbcast.jellyfin.browse.images

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.httpMethod
import io.ktor.server.request.uri
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import nzbcast.api.NzbCore
import nzbcast.api.redactUri
import nzbcast.jellyfin.browse.BrowseCatalog
import nzbcast.jellyfin.browse.BrowsePath
import nzbcast.jellyfin.http.JellyfinPath
import nzbcast.jellyfin.http.JellyfinQuery
import nzbcast.jellyfin.http.jellyfinGet
import nzbcast.jellyfin.http.jellyfinHead
import nzbcast.jellyfin.http.jellyfinToken
import nzbcast.jellyfin.http.query
import nzbcast.jellyfin.items.images.ImageType
import nzbcast.jellyfin.items.images.sizedFor

private val logger = KotlinLogging.logger {}
private const val IMAGE_CACHE_CONTROL = "public, max-age=86400"

/** Pictures of items, proxied from TMDB in the size asked for so clients that drop 302 redirects still load them. */
internal class ImageRoutes(
    private val core: NzbCore,
    private val catalog: BrowseCatalog,
    private val imageFetcher: ImageFetcher,
) {
    fun mount(route: Route) = with(route) {
        for (path in BrowsePath.IMAGE_PATHS) {
            jellyfinGet(path) { call.respondImage(headOnly = false) }
            jellyfinHead(path) { call.respondImage(headOnly = true) }
        }
    }

    private suspend fun ApplicationCall.respondImage(headOnly: Boolean) {
        val itemId = parameters[JellyfinPath.PARAM_ITEM_ID].orEmpty()
        val kind = parameters[JellyfinPath.PARAM_KIND].orEmpty()

        val token = jellyfinToken(
            headers = request.headers,
            query = request.queryParameters,
        )

        val signedIn = core.isSignedIn(token)
        val url = catalog.imageUrl(
            itemId = itemId,
            kind = kind,
            signedIn = signedIn,
        ) ?: run {
            val method = request.httpMethod.value
            logger.warn { "Jellyfin image missing: $method ${redactUri(request.uri)} (signedIn=$signedIn)" }
            return respond(HttpStatusCode.NotFound)
        }

        val width = (query(JellyfinQuery.MAX_WIDTH) ?: query(JellyfinQuery.FILL_WIDTH))?.toIntOrNull()
        val height = (query(JellyfinQuery.MAX_HEIGHT) ?: query(JellyfinQuery.FILL_HEIGHT))?.toIntOrNull()
        val result = imageFetcher.fetch(
            url = url.sizedFor(
                requestedWidth = width,
                requestedHeight = height,
                kind = ImageType.parse(kind),
            ),
            headOnly = headOnly,
        )

        when (result) {
            ImageFetchResult.Missing -> respond(HttpStatusCode.NotFound)
            ImageFetchResult.Unavailable -> respond(HttpStatusCode.BadGateway)
            is ImageFetchResult.Found -> {
                response.header(
                    name = HttpHeaders.CacheControl,
                    value = IMAGE_CACHE_CONTROL,
                )
                if (headOnly) {
                    response.header(
                        name = HttpHeaders.ContentType,
                        value = result.contentType.toString(),
                    )
                    return respond(HttpStatusCode.OK)
                }

                respondBytes(
                    bytes = result.bytes,
                    contentType = result.contentType,
                )
            }
        }
    }
}
