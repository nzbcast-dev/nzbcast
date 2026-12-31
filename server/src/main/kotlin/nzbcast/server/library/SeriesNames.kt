package nzbcast.server.library

import nzbcast.shared.catalog.MediaType
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.selectAll

/** Names for the shows in [tmdbIds], from watch progress first and then My List. Call inside a transaction. */
internal fun resolveSeriesNames(tmdbIds: List<Int>): Map<Int, String> {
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
