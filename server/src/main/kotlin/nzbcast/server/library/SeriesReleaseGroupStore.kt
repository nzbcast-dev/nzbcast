package nzbcast.server.library

import nzbcast.shared.catalog.MediaType
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteAll
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.upsert

/** Remembers the release group last watched through for each series, so future episodes prefer the same group. */
class SeriesReleaseGroupStore(
    private val database: Database,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun groupFor(tmdbId: Int): String? = database.query {
        SeriesReleaseGroupTable
            .selectAll()
            .where { SeriesReleaseGroupTable.tmdbId eq tmdbId }
            .singleOrNull()
            ?.get(SeriesReleaseGroupTable.releaseGroup)
    }

    suspend fun listAll(): List<SeriesReleaseGroup> = database.query {
        val rows = SeriesReleaseGroupTable
            .selectAll()
            .orderBy(
                SeriesReleaseGroupTable.updatedAt to SortOrder.DESC,
                SeriesReleaseGroupTable.tmdbId to SortOrder.ASC,
            )
            .map { row ->
                SeriesReleaseGroup(
                    tmdbId = row[SeriesReleaseGroupTable.tmdbId],
                    releaseGroup = row[SeriesReleaseGroupTable.releaseGroup],
                    seriesName = row[SeriesReleaseGroupTable.seriesName]?.takeIf { it.isNotBlank() },
                )
            }
        val missingIds = rows.filter { it.seriesName == null }.map { it.tmdbId }
        if (missingIds.isEmpty()) return@query rows

        val fallbackNames = resolveSeriesNames(missingIds)
        rows.map { row -> row.copy(seriesName = row.seriesName ?: fallbackNames[row.tmdbId]) }
    }

    suspend fun remember(
        tmdbId: Int,
        releaseGroup: String,
        seriesName: String? = null,
    ) = database.query {
        val cleanName = seriesName?.trim()?.takeIf { it.isNotEmpty() }
        val existing = SeriesReleaseGroupTable
            .selectAll()
            .where { SeriesReleaseGroupTable.tmdbId eq tmdbId }
            .singleOrNull()

        val currentGroup = existing?.get(SeriesReleaseGroupTable.releaseGroup)
        val currentName = existing?.get(SeriesReleaseGroupTable.seriesName)
        val resolvedName = cleanName ?: currentName

        if (currentGroup == releaseGroup && currentName == resolvedName) return@query

        SeriesReleaseGroupTable.upsert {
            it[SeriesReleaseGroupTable.tmdbId] = tmdbId
            it[SeriesReleaseGroupTable.releaseGroup] = releaseGroup
            it[SeriesReleaseGroupTable.seriesName] = resolvedName
            it[updatedAt] = clock()
        }
        Unit
    }

    suspend fun clear(tmdbId: Int) = database.query {
        SeriesReleaseGroupTable.deleteWhere { SeriesReleaseGroupTable.tmdbId eq tmdbId }
        Unit
    }

    suspend fun clearAll() = database.query {
        SeriesReleaseGroupTable.deleteAll()
        Unit
    }

    private fun resolveSeriesNames(tmdbIds: List<Int>): Map<Int, String> {
        val names = mutableMapOf<Int, String>()
        ProgressTable
            .selectAll()
            .where {
                (ProgressTable.type eq MediaType.SHOW.name) and
                    (ProgressTable.tmdbId inList tmdbIds)
            }
            .orderBy(ProgressTable.updatedAt to SortOrder.DESC)
            .forEach { row ->
                val name = row[ProgressTable.name].takeIf { it.isNotBlank() } ?: return@forEach
                names.putIfAbsent(row[ProgressTable.tmdbId], name)
            }

        val remaining = tmdbIds.filterNot { it in names }
        if (remaining.isEmpty()) return names

        MyListTable
            .selectAll()
            .where {
                (MyListTable.type eq MediaType.SHOW.name) and
                    (MyListTable.tmdbId inList remaining)
            }
            .forEach { row ->
                val name = row[MyListTable.name].takeIf { it.isNotBlank() } ?: return@forEach
                names.putIfAbsent(row[MyListTable.tmdbId], name)
            }
        return names
    }
}
