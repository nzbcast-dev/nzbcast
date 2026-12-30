package nzbcast.server.logs

import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals

class LogBufferTest {
    private val noon = { LocalTime.NOON }

    @Test
    fun `lines after a seq come back in order and the oldest fall out`() {
        val logs = LogBuffer(
            capacity = 3,
            clock = noon,
        )
        listOf("one", "two", "three", "four").forEach { logs.add(it) }
        assertEquals(listOf("two", "three", "four"), logs.after(-1).map { it.text })
        assertEquals(listOf("four"), logs.after(2).map { it.text })
        assertEquals("12:00:00", logs.after(2).single().time)
    }

    @Test
    fun `keys and passwords are hidden`() {
        val logs = LogBuffer(clock = noon)
        logs.add("GET https://indexer.example/api?t=search&apikey=abc123&q=x password=hunter2")
        assertEquals(
            expected = "GET https://indexer.example/api?t=search&apikey=***&q=x password=***",
            actual = logs.after(-1).single().text,
        )
    }

    @Test
    fun `quoted tokens and passwords in headers and JSON are hidden`() {
        val logs = LogBuffer(clock = noon)
        logs.add("""Authorization: MediaBrowser Client="Swiftfin", Token="abc123"""")
        logs.add("""body {"Username":"me","Pw":"two words","HasPassword":true}""")
        assertEquals(
            expected = listOf(
                """Authorization: MediaBrowser Client="Swiftfin", Token="***"""",
                """body {"Username":"me","Pw":"***","HasPassword":true}""",
            ),
            actual = logs.after(-1).map { it.text },
        )
    }
}
