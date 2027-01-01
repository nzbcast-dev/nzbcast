package nzbcast.desktop.macos

import kotlin.io.path.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class InstalledExecutableTest {
    @Test
    fun `an app in the Applications folder is installed`() {
        val appPath = "/Applications/NzbCast.app/Contents/MacOS/NzbCast"

        assertEquals(
            expected = Path(appPath),
            actual = installedExecutable(appPath),
        )
    }

    @Test
    fun `an app run from the disk image is not installed`() {
        assertNull(installedExecutable("/Volumes/NzbCast/NzbCast.app/Contents/MacOS/NzbCast"))
    }

    @Test
    fun `a downloaded app that was never moved is not installed`() {
        val temporaryPath = "/private/var/folders/ab/T/AppTranslocation/1234/d/NzbCast.app/Contents/MacOS/NzbCast"

        assertNull(installedExecutable(temporaryPath))
    }

    @Test
    fun `an app run by Gradle has no path`() {
        assertNull(installedExecutable(appPath = null))
    }
}
