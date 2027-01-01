package nzbcast.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class TrayControllerTest {
    private val openedUrls = mutableListOf<String>()
    private var quitCount = 0

    @Test
    fun `the menu items open the settings and logs pages`() = runTest {
        val controller = controller(scope = backgroundScope)

        controller.onSettingsClicked()
        controller.onLogsClicked()

        assertEquals(
            expected = listOf("http://localhost:8700/settings", "http://localhost:8700/logs"),
            actual = openedUrls,
        )
    }

    @Test
    fun `the state follows the server`() = runTest {
        val server = ServerRunner { onStarted -> onStarted() }
        val controller = controller(
            scope = backgroundScope,
            server = server,
        )

        server.start()

        controller.state.first { it.server == ServerState.Running }
    }

    @Test
    fun `the quit item ends the app`() = runTest {
        controller(scope = backgroundScope).onQuitClicked()

        assertEquals(
            expected = 1,
            actual = quitCount,
        )
    }

    @Test
    fun `toggling start at login updates the state`() = runTest(UnconfinedTestDispatcher()) {
        val controller = controller(
            scope = backgroundScope,
            loginItem = FakeLoginItem(),
        )

        controller.onStartAtLoginToggled(true)
        assertEquals(
            expected = true,
            actual = controller.state.value.startsAtLogin,
        )

        controller.onStartAtLoginToggled(false)
        assertEquals(
            expected = false,
            actual = controller.state.value.startsAtLogin,
        )
    }

    @Test
    fun `start at login stays off when it cannot be changed`() = runTest(UnconfinedTestDispatcher()) {
        val controller = controller(
            scope = backgroundScope,
            loginItem = FakeLoginItem(writable = false),
        )

        controller.onStartAtLoginToggled(true)

        assertEquals(
            expected = false,
            actual = controller.state.value.startsAtLogin,
        )
    }

    @Test
    fun `start at login is not offered without a login item`() = runTest {
        assertNull(controller(scope = backgroundScope).state.value.startsAtLogin)
    }

    private fun controller(
        scope: CoroutineScope,
        server: ServerRunner = ServerRunner {},
        loginItem: LoginItem? = null,
    ) = TrayController(
        server = server,
        loginItem = loginItem,
        scope = scope,
        openInBrowser = { openedUrls += it },
        quit = { quitCount++ },
    )
}
