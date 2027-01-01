package nzbcast.desktop

import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.createDirectories
import kotlin.io.path.createFile
import kotlin.io.path.createTempDirectory
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalPathApi::class)
class FfprobeCommandTest {
    private val resourcesDir: Path = createTempDirectory()

    @AfterTest
    fun deleteResources() = resourcesDir.deleteRecursively()

    @Test
    fun `an app that brings ffprobe uses its own`() {
        val bundled = resourcesDir.resolve("ffmpeg").createDirectories().resolve("ffprobe").createFile()

        assertEquals(
            expected = bundled.toString(),
            actual = ffprobeCommand(
                resourcesDir = resourcesDir.toString(),
                isWindows = false,
            ),
        )
    }

    @Test
    fun `a Windows app that brings ffprobe exe uses its own`() {
        val bundled = resourcesDir.resolve("ffmpeg").createDirectories().resolve("ffprobe.exe").createFile()

        assertEquals(
            expected = bundled.toString(),
            actual = ffprobeCommand(
                resourcesDir = resourcesDir.toString(),
                isWindows = true,
            ),
        )
    }

    @Test
    fun `an app without its own ffprobe uses the one on the PATH`() {
        assertEquals(
            expected = "ffprobe",
            actual = ffprobeCommand(resourcesDir = resourcesDir.toString()),
        )
    }

    @Test
    fun `a run without app resources uses the one on the PATH`() {
        assertEquals(
            expected = "ffprobe",
            actual = ffprobeCommand(resourcesDir = null),
        )
    }
}
