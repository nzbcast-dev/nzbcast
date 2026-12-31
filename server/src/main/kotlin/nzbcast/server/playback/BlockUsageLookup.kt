package nzbcast.server.playback

import nzbcast.server.library.BlockUsageStore

/** Usage by block account from the live [tracker], or the saved totals without one; null when neither exists. */
internal suspend fun blockUsageByAccountKey(
    tracker: BlockUsageTracker?,
    store: BlockUsageStore?,
): Map<String, BlockUsageSnapshot>? = when {
    tracker != null -> tracker.usageByAccountKey()
    store != null -> store.all().mapValues { [_, totals] -> totals.toSnapshot() }
    else -> null
}
