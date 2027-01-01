package nzbcast.server

import java.nio.file.Path

/** An environment that keeps the server's settings and data in [dir], with nothing set up yet. */
internal fun environmentIn(dir: Path): Map<String, String> = mapOf(
    "NZBCAST_CONFIG_DIR" to dir.toString(),
    "NZBCAST_DATA_DIR" to dir.toString(),
)
