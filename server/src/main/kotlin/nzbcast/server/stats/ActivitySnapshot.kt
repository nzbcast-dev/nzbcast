package nzbcast.server.stats

/** Atomic readout of the main activity history and per-pool throughput histories from [StatsCollector]. */
internal data class ActivitySnapshot(
    val history: ActivityHistory,
    val poolHistories: List<List<Long>>,
) {
    fun poolHistory(poolIndex: Int): List<Long> =
        poolHistories.getOrElse(poolIndex) { List(ACTIVITY_HISTORY_POINTS) { 0L } }
}
