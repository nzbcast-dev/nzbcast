package nzbcast.server.library

import nzbcast.api.SubtitleSelection
import nzbcast.api.SubtitleTrackKind
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteAll
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.upsert

private const val SUBTITLE_MODE_OFF = "OFF"
private const val SUBTITLE_MODE_TRACK = "TRACK"
private const val MAX_LANGUAGE_CODE_LENGTH = 32

/** Remembers per-series audio and subtitle track preferences so subsequent episodes start on the viewer's choice. */
class SeriesTrackSelectionStore(
    private val database: Database,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun selectionFor(tmdbId: Int): SeriesTrackSelection? = database.query {
        rowFor(tmdbId)?.toSeriesTrackSelection()
    }

    suspend fun listAll(): List<SeriesTrackSelection> = database.query {
        val rows = SeriesTrackSelectionTable
            .selectAll()
            .orderBy(
                SeriesTrackSelectionTable.updatedAt to SortOrder.DESC,
                SeriesTrackSelectionTable.tmdbId to SortOrder.ASC,
            )
            .map { it.toSeriesTrackSelection() }
        val missingIds = rows.filter { it.seriesName == null }.map { it.tmdbId }
        if (missingIds.isEmpty()) return@query rows

        val fallbackNames = resolveSeriesNames(missingIds)
        rows.map { row -> row.copy(seriesName = row.seriesName ?: fallbackNames[row.tmdbId]) }
    }

    /**
     * Remembers [audioLanguage]. A subtitle choice already saved stays, and goes with this audio from now on when it
     * is also the [playingSubtitle] on screen.
     */
    suspend fun rememberAudio(
        tmdbId: Int,
        audioLanguage: String,
        playingSubtitle: SubtitleSelection? = null,
        seriesName: String? = null,
    ) {
        val normalized = audioLanguage.normalizedCode() ?: return

        database.query {
            val existing = rowFor(tmdbId)

            val resolvedName = resolvedSeriesName(
                seriesName = seriesName,
                existing = existing,
            )
            val saved = existing?.toSeriesTrackSelection()
            val keepsSubtitle = saved?.subtitle != null && saved.subtitle == playingSubtitle
            val resolvedSubtitleAudio = if (keepsSubtitle) normalized else saved?.subtitleAudioLanguage

            if (
                existing?.get(SeriesTrackSelectionTable.audioLanguage) == normalized &&
                saved?.subtitleAudioLanguage == resolvedSubtitleAudio &&
                existing[SeriesTrackSelectionTable.seriesName] == resolvedName
            ) {
                return@query
            }

            SeriesTrackSelectionTable.upsert {
                it[SeriesTrackSelectionTable.tmdbId] = tmdbId
                it[SeriesTrackSelectionTable.audioLanguage] = normalized
                it[subtitleMode] = existing?.get(SeriesTrackSelectionTable.subtitleMode)
                it[subtitleLanguage] = existing?.get(SeriesTrackSelectionTable.subtitleLanguage)
                it[subtitleKind] = existing?.get(SeriesTrackSelectionTable.subtitleKind)
                it[subtitleAudioLanguage] = resolvedSubtitleAudio
                it[SeriesTrackSelectionTable.seriesName] = resolvedName
                it[updatedAt] = clock()
            }
            Unit
        }
    }

    /** Remembers [subtitle], chosen while [audioLanguage] was playing (null when that audio was untagged). */
    suspend fun rememberSubtitle(
        tmdbId: Int,
        subtitle: SubtitleSelection,
        audioLanguage: String? = null,
        seriesName: String? = null,
    ) = database.query {
        val existing = rowFor(tmdbId)

        val resolvedName = resolvedSeriesName(
            seriesName = seriesName,
            existing = existing,
        )
        val columns = subtitle.toColumns()
        val playingAudio = audioLanguage?.normalizedCode()

        if (
            existing?.get(SeriesTrackSelectionTable.subtitleMode) == columns.mode &&
            existing[SeriesTrackSelectionTable.subtitleLanguage] == columns.language &&
            existing[SeriesTrackSelectionTable.subtitleKind] == columns.kind &&
            existing[SeriesTrackSelectionTable.subtitleAudioLanguage] == playingAudio &&
            existing[SeriesTrackSelectionTable.seriesName] == resolvedName
        ) {
            return@query
        }

        SeriesTrackSelectionTable.upsert {
            it[SeriesTrackSelectionTable.tmdbId] = tmdbId
            it[SeriesTrackSelectionTable.audioLanguage] = existing?.get(SeriesTrackSelectionTable.audioLanguage)
            it[subtitleMode] = columns.mode
            it[subtitleLanguage] = columns.language
            it[subtitleKind] = columns.kind
            it[subtitleAudioLanguage] = playingAudio
            it[SeriesTrackSelectionTable.seriesName] = resolvedName
            it[updatedAt] = clock()
        }
        Unit
    }

    suspend fun clear(tmdbId: Int) = database.query {
        SeriesTrackSelectionTable.deleteWhere { SeriesTrackSelectionTable.tmdbId eq tmdbId }
        Unit
    }

    suspend fun clearAll() = database.query {
        SeriesTrackSelectionTable.deleteAll()
        Unit
    }
}

private fun resolvedSeriesName(
    seriesName: String?,
    existing: ResultRow?,
): String? = seriesName?.trim()?.takeIf { it.isNotEmpty() }
    ?: existing?.get(SeriesTrackSelectionTable.seriesName)

private fun rowFor(tmdbId: Int): ResultRow? = SeriesTrackSelectionTable
    .selectAll()
    .where { SeriesTrackSelectionTable.tmdbId eq tmdbId }
    .singleOrNull()

private fun String.normalizedCode(): String? =
    trim().lowercase().takeIf { it.isNotEmpty() && it.length <= MAX_LANGUAGE_CODE_LENGTH }

private fun ResultRow.toSeriesTrackSelection(): SeriesTrackSelection {
    val subtitle = when (this[SeriesTrackSelectionTable.subtitleMode]) {
        SUBTITLE_MODE_OFF -> SubtitleSelection.Off
        SUBTITLE_MODE_TRACK -> {
            val kind = this[SeriesTrackSelectionTable.subtitleKind]
                ?.let { runCatching { SubtitleTrackKind.valueOf(it) }.getOrNull() }
                ?: SubtitleTrackKind.DIALOGUE
            SubtitleSelection.Track(
                language = this[SeriesTrackSelectionTable.subtitleLanguage]?.takeIf { it.isNotBlank() },
                kind = kind,
            )
        }
        else -> null
    }

    return SeriesTrackSelection(
        tmdbId = this[SeriesTrackSelectionTable.tmdbId],
        audioLanguage = this[SeriesTrackSelectionTable.audioLanguage]?.takeIf { it.isNotBlank() },
        subtitle = subtitle,
        subtitleAudioLanguage = this[SeriesTrackSelectionTable.subtitleAudioLanguage]?.takeIf { it.isNotBlank() },
        seriesName = this[SeriesTrackSelectionTable.seriesName]?.takeIf { it.isNotBlank() },
    )
}

private fun SubtitleSelection.toColumns(): SubtitleColumns = when (this) {
    SubtitleSelection.Off -> SubtitleColumns(mode = SUBTITLE_MODE_OFF)
    is SubtitleSelection.Track -> SubtitleColumns(
        mode = SUBTITLE_MODE_TRACK,
        language = language?.normalizedCode(),
        kind = kind.name,
    )
}
