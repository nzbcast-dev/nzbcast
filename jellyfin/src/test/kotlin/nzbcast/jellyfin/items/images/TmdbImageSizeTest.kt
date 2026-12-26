package nzbcast.jellyfin.items.images

import kotlin.test.Test
import kotlin.test.assertEquals

class TmdbImageSizeTest {
    private val poster = "https://image.tmdb.org/t/p/w342/abc.jpg"
    private val backdrop = "https://image.tmdb.org/t/p/w1280/bg.jpg"

    @Test
    fun `a picture wider than the stored size comes at the original size`() {
        assertEquals("https://image.tmdb.org/t/p/original/abc.jpg", poster.sizedFor(1000))
    }

    @Test
    fun `a picture taller than the stored size comes at the original size`() {
        assertEquals(
            expected = "https://image.tmdb.org/t/p/original/abc.jpg",
            actual = poster.sizedFor(
                requestedWidth = null,
                requestedHeight = 600,
                kind = ImageType.PRIMARY,
            ),
        )
        assertEquals(
            expected = "https://image.tmdb.org/t/p/original/bg.jpg",
            actual = backdrop.sizedFor(
                requestedWidth = null,
                requestedHeight = 1080,
                kind = ImageType.BACKDROP,
            ),
        )
    }

    @Test
    fun `an unsized backdrop comes at the original size`() {
        assertEquals(
            expected = "https://image.tmdb.org/t/p/original/bg.jpg",
            actual = backdrop.sizedFor(
                requestedWidth = null,
                requestedHeight = null,
                kind = ImageType.BACKDROP,
            ),
        )
    }

    @Test
    fun `a backdrop within the stored width or height keeps it`() {
        assertEquals(
            expected = backdrop,
            actual = backdrop.sizedFor(
                requestedWidth = 600,
                requestedHeight = null,
                kind = ImageType.BACKDROP,
            ),
        )
        assertEquals(
            expected = backdrop,
            actual = backdrop.sizedFor(
                requestedWidth = null,
                requestedHeight = 720,
                kind = ImageType.BACKDROP,
            ),
        )
    }

    @Test
    fun `a picture no wider than the stored size, or of no stated width, keeps it`() {
        assertEquals(poster, poster.sizedFor(342))
        assertEquals(poster, poster.sizedFor(null))
        assertEquals(
            expected = poster,
            actual = poster.sizedFor(
                requestedWidth = null,
                requestedHeight = 500,
                kind = ImageType.PRIMARY,
            ),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/original/logo.png",
            "https://image.tmdb.org/t/p/original/logo.png".sizedFor(4000),
        )
    }
}
