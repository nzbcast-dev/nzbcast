package nzbcast.server.settings

import nzbcast.server.sources.IndexerStatus

/** A cached indexer health check result paired with when it was recorded. */
data class CachedIndexerStatus(
    val status: IndexerStatus,
    val checkedAtEpochMs: Long,
)
