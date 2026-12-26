package nzbcast.jellyfin.browse.images

import io.ktor.http.ContentType

/** What fetching an upstream item image came to. */
internal sealed interface ImageFetchResult {
    class Found(
        val bytes: ByteArray,
        val contentType: ContentType,
    ) : ImageFetchResult

    /** Upstream returned 404 for the image URL. */
    data object Missing : ImageFetchResult

    /** Upstream could not be reached or answered with an error. */
    data object Unavailable : ImageFetchResult
}
