package nzbcast.jellyfin.items.images

private val TMDB_WIDTH = Regex("/t/p/w(\\d+)/")
private const val ORIGINAL_SEGMENT = "/t/p/original/"
private const val BACKDROP_ASPECT_WIDTH = 16
private const val BACKDROP_ASPECT_HEIGHT = 9
private const val POSTER_ASPECT_WIDTH = 2
private const val POSTER_ASPECT_HEIGHT = 3

/**
 * [this] TMDB picture address at TMDB's original size when the client asks for more pixels than the stored size
 * gives (by width or height), or for an un-sized backdrop so TV hero banners stay sharp. Other addresses are
 * returned unchanged.
 */
internal fun String.sizedFor(
    requestedWidth: Int?,
    requestedHeight: Int? = null,
    kind: ImageType? = null,
): String {
    val size = TMDB_WIDTH.find(this) ?: return this
    if (kind == ImageType.BACKDROP && requestedWidth == null && requestedHeight == null) {
        return replaceRange(
            range = size.range,
            replacement = ORIGINAL_SEGMENT,
        )
    }

    val storedWidth = size.groupValues[1].toInt()
    val requestedWidthExceeds = requestedWidth != null && requestedWidth > storedWidth
    val requestedHeightExceeds = requestedHeight != null && estimatedWidth(
        height = requestedHeight,
        kind = kind,
    ) > storedWidth
    if (!requestedWidthExceeds && !requestedHeightExceeds) return this

    return replaceRange(
        range = size.range,
        replacement = ORIGINAL_SEGMENT,
    )
}

private fun estimatedWidth(
    height: Int,
    kind: ImageType?,
): Int = when (kind) {
    ImageType.BACKDROP -> height * BACKDROP_ASPECT_WIDTH / BACKDROP_ASPECT_HEIGHT
    else -> height * POSTER_ASPECT_WIDTH / POSTER_ASPECT_HEIGHT
}
