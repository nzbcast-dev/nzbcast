package nzbcast.server.stats

/** A snapshot of this collector alone, with one configured indexer by default and nothing else behind it. */
fun StatsCollector.testSnapshot(
    configuredIndexers: List<ConfiguredIndexer> = listOf(
        ConfiguredIndexer(
            slot = 1,
            name = "indexer",
        ),
    ),
): ServerStatsSnapshot = snapshot(
    usenetPools = emptyList(),
    configuredIndexers = configuredIndexers,
    library = LibraryStats(
        failedReleases = 0L,
        unavailableTitles = 0L,
        hiddenTitles = 0L,
        releaseGroupLocks = 0L,
        trackSelections = 0L,
        myListCount = 0L,
        continueWatchingCount = 0L,
    ),
)

fun StatsCollector.playbackStats(): PlaybackStats = testSnapshot().playback

fun StatsCollector.searchStats(): SearchStats = testSnapshot().search
