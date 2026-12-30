package nzbcast.server.library

import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.upsert

/** Stores cumulative article and byte usage per Usenet block account across restarts. */
class BlockUsageStore(
    private val database: Database,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Reads all rows synchronously for startup initialization before the server accepts streams. */
    fun loadAllBlocking(): Map<String, BlockUsageTotals> = transaction(database) { readAll() }

    suspend fun all(): Map<String, BlockUsageTotals> = database.query { readAll() }

    suspend fun add(
        accountKey: String,
        host: String,
        articlesDelta: Long,
        bytesDelta: Long,
    ) {
        if (articlesDelta <= 0L && bytesDelta <= 0L) return

        database.query {
            val existing = BlockUsageTable
                .selectAll()
                .where { BlockUsageTable.accountKey eq accountKey }
                .singleOrNull()

            val nextArticles = (existing?.get(BlockUsageTable.articles) ?: 0L) + articlesDelta.coerceAtLeast(0L)
            val nextBytes = (existing?.get(BlockUsageTable.bytes) ?: 0L) + bytesDelta.coerceAtLeast(0L)

            BlockUsageTable.upsert {
                it[BlockUsageTable.accountKey] = accountKey
                it[BlockUsageTable.host] = host
                it[articles] = nextArticles
                it[bytes] = nextBytes
                it[updatedAt] = clock()
            }
            Unit
        }
    }

    suspend fun reset(accountKey: String) = database.query {
        BlockUsageTable.deleteWhere { BlockUsageTable.accountKey eq accountKey }
        Unit
    }

    private fun readAll(): Map<String, BlockUsageTotals> = BlockUsageTable
        .selectAll()
        .map { it.toTotals() }
        .associateBy { it.accountKey }

    private fun ResultRow.toTotals(): BlockUsageTotals = BlockUsageTotals(
        accountKey = this[BlockUsageTable.accountKey],
        host = this[BlockUsageTable.host],
        articles = this[BlockUsageTable.articles],
        bytes = this[BlockUsageTable.bytes],
        updatedAt = this[BlockUsageTable.updatedAt],
    )
}
