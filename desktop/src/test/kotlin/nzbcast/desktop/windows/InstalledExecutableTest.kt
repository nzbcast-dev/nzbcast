package nzbcast.desktop.windows

import kotlin.io.path.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InstalledExecutableTest {
    @Test
    fun `an installed app returns its executable path`() {
        val appPath = """C:\Users\Alice\AppData\Local\Programs\NzbCast\NzbCast.exe"""

        assertEquals(
            expected = Path(appPath),
            actual = installedExecutable(appPath),
        )
    }

    @Test
    fun `an app run by Gradle has no path`() {
        assertNull(installedExecutable(appPath = null))
    }

    @Test
    fun `a blank path is ignored`() {
        assertNull(installedExecutable(appPath = "   "))
    }
}
