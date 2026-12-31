package nzbcast.server.sources

import java.time.ZonedDateTime

/**
 * One search result. [link] is the NZB download URL, which carries the indexer key; [indexerIndex] is its source index.
 */
data class NewznabItem(
    val guid: String,
    val title: String,
    val link: String,
    val sizeBytes: Long,
    val published: ZonedDateTime?,
    val indexerIndex: Int = 0,
)
