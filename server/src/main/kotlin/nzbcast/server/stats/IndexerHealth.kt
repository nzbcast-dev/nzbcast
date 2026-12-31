package nzbcast.server.stats

import kotlinx.serialization.Serializable

/** Whether an indexer answered when it was last checked or searched. */
@Serializable
enum class IndexerHealth {
    WORKING,
    FAILED,
    UNCHECKED,
}
