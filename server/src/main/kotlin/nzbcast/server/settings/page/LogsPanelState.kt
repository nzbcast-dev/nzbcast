package nzbcast.server.settings.page

import nzbcast.server.logs.LogLine

internal data class LogsPanelState(
    val lines: List<LogLine>,
    val maxLines: Int,
    val requestLoggingEnabled: Boolean,
)
