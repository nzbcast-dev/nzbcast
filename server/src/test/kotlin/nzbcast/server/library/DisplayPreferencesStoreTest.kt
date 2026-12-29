package nzbcast.server.library

import kotlinx.coroutines.runBlocking
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DisplayPreferencesStoreTest {
    @Test
    fun `save and get persist by normalized id and client across reopens`() = runBlocking {
        val file = createTempDirectory().resolve("library.db")
        val firstStore = DisplayPreferencesStore(LibraryDatabase.open(file))

        assertNull(
            firstStore.get(
                id = "usersettings",
                client = "Swiftfin",
            ),
        )

        firstStore.save(
            id = " UserSettings ",
            client = " Swiftfin ",
            payload = """{"SortBy":"DateCreated"}""",
        )
        firstStore.save(
            id = "usersettings",
            client = "Findroid",
            payload = """{"SortBy":"SortName"}""",
        )

        val reopened = DisplayPreferencesStore(LibraryDatabase.open(file))
        assertEquals(
            expected = """{"SortBy":"DateCreated"}""",
            actual = reopened.get(
                id = "usersettings",
                client = "swiftfin",
            ),
        )
        assertEquals(
            expected = """{"SortBy":"SortName"}""",
            actual = reopened.get(
                id = "USERSETTINGS",
                client = "findroid",
            ),
        )

        reopened.save(
            id = "usersettings",
            client = "swiftfin",
            payload = """{"SortBy":"CommunityRating"}""",
        )
        assertEquals(
            expected = """{"SortBy":"CommunityRating"}""",
            actual = reopened.get(
                id = "usersettings",
                client = "Swiftfin",
            ),
        )
    }

    @Test
    fun `blank id is ignored`() = runBlocking {
        val file = createTempDirectory().resolve("library.db")
        val store = DisplayPreferencesStore(LibraryDatabase.open(file))

        store.save(
            id = "   ",
            client = "Swiftfin",
            payload = """{"a":1}""",
        )

        assertNull(
            store.get(
                id = "   ",
                client = "Swiftfin",
            ),
        )
    }

    @Test
    fun `user configuration is isolated from client display preferences keys`() = runBlocking {
        val file = createTempDirectory().resolve("library.db")
        val store = DisplayPreferencesStore(LibraryDatabase.open(file))

        store.saveUserConfiguration("""{"OrderedViews":["10"]}""")
        store.save(
            id = "user-configuration",
            client = "system",
            payload = """{"SortBy":"SortName"}""",
        )

        assertEquals(
            expected = """{"OrderedViews":["10"]}""",
            actual = store.getUserConfiguration(),
        )
        assertEquals(
            expected = """{"SortBy":"SortName"}""",
            actual = store.get(
                id = "user-configuration",
                client = "system",
            ),
        )
    }
}
