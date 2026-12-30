package nzbcast.server.playback

import io.github.carterhudson.usenet.NntpServer
import nzbcast.server.BLOCK_BYTES_PER_GB
import java.util.Locale

private const val BYTES_PER_KB = 1_000L
private const val BYTES_PER_MB = 1_000_000L

/**
 * Formats a per-minute summary line for the Logs page, e.g.:
 * "Block accounts supplied 85 articles (62.5 MB) in the last minute: news.block.example 80 (60.0 MB), ..."
 */
internal fun blockUsageLine(
    blocks: List<NntpServer>,
    addedArticles: List<Long>,
    addedBytes: List<Long>,
): String {
    val totalArticles = addedArticles.sum()
    val totalBytesSuffix = bytesSuffix(addedBytes.sum())

    val perBlock = blocks.indices
        .mapNotNull { index ->
            val count = addedArticles.getOrElse(index) { 0L }
            if (count <= 0L) return@mapNotNull null

            val suffix = bytesSuffix(addedBytes.getOrElse(index) { 0L })
            "${blocks[index].host} $count$suffix"
        }
        .joinToString()

    return "Block accounts supplied $totalArticles articles$totalBytesSuffix in the last minute: $perBlock"
}

/** Formats decimal byte counts to match GB quota caps (B, KB, MB, GB). */
internal fun formatBlockBytes(bytes: Long): String = when {
    bytes < BYTES_PER_KB -> "$bytes B"
    bytes < BYTES_PER_MB -> String.format(
        Locale.US,
        "%.1f KB",
        bytes / BYTES_PER_KB.toDouble(),
    )
    bytes < BLOCK_BYTES_PER_GB -> String.format(
        Locale.US,
        "%.1f MB",
        bytes / BYTES_PER_MB.toDouble(),
    )
    else -> String.format(
        Locale.US,
        "%.2f GB",
        bytes / BLOCK_BYTES_PER_GB.toDouble(),
    )
}

private fun bytesSuffix(bytes: Long): String =
    if (bytes > 0L) " (${formatBlockBytes(bytes)})" else ""
