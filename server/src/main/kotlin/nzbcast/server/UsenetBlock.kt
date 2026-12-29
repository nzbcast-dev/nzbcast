package nzbcast.server

import io.github.carterhudson.usenet.NntpServer

/** One configured Usenet block server paired with its `USENET_BLOCK_<slot>_*` slot number. */
data class UsenetBlock(
    val slot: Int,
    val server: NntpServer,
)
