package nzbcast.server

import io.github.carterhudson.usenet.NntpServer

internal const val BLOCK_BYTES_PER_GB = 1_000_000_000L

/** One configured Usenet block server paired with its `USENET_BLOCK_<slot>_*` slot number and optional GB quota. */
data class UsenetBlock(
    val slot: Int,
    val server: NntpServer,
    val quotaGb: Int? = null,
) {
    /** Stable identity key so persisted usage survives reordering or removing other block accounts. */
    val accountKey: String
        get() = blockAccountKey(
            host = server.host,
            port = server.port,
            username = server.username,
        )

    /** Quota cap in decimal bytes (10^9 bytes per GB), or null when unlimited. */
    val quotaBytes: Long?
        get() = quotaGb?.gbToBytes()
}

/** Converts a decimal gigabyte cap to bytes (10^9 bytes per GB). */
internal fun Int.gbToBytes(): Long = toLong() * BLOCK_BYTES_PER_GB

/** Normalized identity key for a block account: `host:port:username`. */
internal fun blockAccountKey(
    host: String,
    port: Int,
    username: String?,
): String = "${host.trim().lowercase()}:$port:${username?.trim().orEmpty()}"
