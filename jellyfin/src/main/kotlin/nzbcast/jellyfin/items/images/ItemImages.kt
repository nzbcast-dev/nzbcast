package nzbcast.jellyfin.items.images

import com.github.benmanes.caffeine.cache.Caffeine
import java.time.Duration

private const val MAX_IMAGE_URLS = 50_000L
private val IMAGE_URL_TTL: Duration = Duration.ofHours(24)

/**
 * TMDB picture addresses for items already sent to a client. Clients ask for an item's pictures by id and kind
 * (Primary, Backdrop, Logo) after listing it, so remembering them here saves a TMDB call per picture.
 */
internal class ItemImages {
    private val urls = Caffeine.newBuilder()
        .maximumSize(MAX_IMAGE_URLS)
        .expireAfterAccess(IMAGE_URL_TTL)
        .build<Pair<String, ImageType>, String>()

    /** Remembers [url] as [itemId]'s [kind] picture and returns the tag clients send back for it. */
    fun put(
        itemId: String,
        kind: ImageType,
        url: String?,
    ): String? {
        url ?: return null
        urls.put(itemId to kind, url)
        return url.hashCode().toUInt().toString(16)
    }

    fun get(
        itemId: String,
        kind: ImageType,
    ): String? = urls.getIfPresent(itemId.replace("-", "").lowercase() to kind)
}
