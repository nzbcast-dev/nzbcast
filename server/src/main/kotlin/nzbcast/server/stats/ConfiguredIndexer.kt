package nzbcast.server.stats

import nzbcast.server.sources.IndexerStatus

/** An enabled indexer as the settings page numbers and names it, with its [status] when a recent check has one. */
data class ConfiguredIndexer(
    val slot: Int,
    val name: String,
    val status: IndexerStatus? = null,
    val statusCheckedAtEpochMs: Long? = null,
)
