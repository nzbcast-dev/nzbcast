package nzbcast.jellyfin.http

import io.ktor.http.HttpStatusCode
import io.ktor.server.engine.defaultExceptionStatusCode
import io.ktor.server.plugins.PayloadTooLargeException
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ReadSmallTextTest {
    @Test
    fun `a body past 64 KB is refused as too large`() = runTest {
        val failure = assertFailsWith<PayloadTooLargeException> {
            ByteReadChannel(ByteArray(65 * 1024)).readSmallText()
        }

        assertEquals(HttpStatusCode.PayloadTooLarge, defaultExceptionStatusCode(failure))
    }

    @Test
    fun `a small body is read`() = runTest {
        assertEquals("""{"Pw":"x"}""", ByteReadChannel("""{"Pw":"x"}""").readSmallText())
    }
}
