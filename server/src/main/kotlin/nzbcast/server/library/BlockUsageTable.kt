package nzbcast.server.library

import org.jetbrains.exposed.v1.core.Table

/** Cumulative per-block-account article and byte usage, keyed by normalized account identity. */
object BlockUsageTable : Table("block_usage") {
    val accountKey = varchar("account_key", 512)
    val host = varchar("host", 256)
    val articles = long("articles")
    val bytes = long("bytes")
    val updatedAt = long("updated_at")

    override val primaryKey = PrimaryKey(accountKey)
}
