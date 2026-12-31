package nzbcast.server.settings

import nzbcast.server.PlaybackBehavior
import nzbcast.server.createOwnerOnlyFile
import nzbcast.server.sources.LanguagePreferences
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readLines
import kotlin.io.path.writeText

internal fun readEnvironment(file: Path): Map<String, String> = if (!file.exists()) {
    emptyMap()
} else {
    file.readLines()
        .filter { '=' in it && !it.trimStart().startsWith("#") }
        .associate { it.substringBefore('=').trim() to it.substringAfter('=') }
}

/** Keeps lines this form does not manage, in place, drops the [removed] names, and replaces or appends the rest. */
internal fun writeEnvironment(
    file: Path,
    values: Map<String, String>,
    removed: Set<String> = emptySet(),
) {
    val existing = (if (file.exists()) file.readLines() else emptyList())
        .filterNot { line -> '=' in line && line.substringBefore('=').trim() in removed }
    val written = mutableSetOf<String>()
    val lines = existing.map { line ->
        val name = line.substringBefore('=').trim()
        if ('=' in line && name in values) {
            written += name
            "$name=${values.getValue(name)}"
        } else {
            line
        }
    } + values.filterKeys { it !in written }.map { [name, value] -> "$name=$value" }
    if (!file.exists()) {
        createOwnerOnlyFile(file)
    }
    file.writeText(lines.joinToString(separator = "\n", postfix = "\n"))
}

/** Persists [languages] and [behavior] to server.env, preserving unrelated keys and removing default language keys. */
internal fun writePlaybackPreferences(
    file: Path,
    languages: LanguagePreferences,
    behavior: PlaybackBehavior,
) {
    val values = buildMap {
        languages.audio?.let { put(KEY_NZBCAST_LANGUAGE, it.code) }
        put(KEY_NZBCAST_SUBTITLE_LANGUAGE, languages.subtitles.code)
        if (languages.subtitlesAlways) {
            put(KEY_NZBCAST_SUBTITLES, ALWAYS_SUBTITLE_MODE)
        }
        put(KEY_NZBCAST_NEXT_EPISODE_AUTO_PLAY, behavior.enableNextEpisodeAutoPlay.toString())
        put(KEY_NZBCAST_HIDE_PLAYED_IN_LATEST, behavior.hidePlayedInLatest.toString())
        put(KEY_NZBCAST_REMEMBER_AUDIO_SELECTIONS, behavior.rememberAudioSelections.toString())
        put(KEY_NZBCAST_REMEMBER_SUBTITLE_SELECTIONS, behavior.rememberSubtitleSelections.toString())
    }
    val removed = buildSet {
        if (languages.audio == null) add(KEY_NZBCAST_LANGUAGE)
        if (!languages.subtitlesAlways) add(KEY_NZBCAST_SUBTITLES)
    }

    writeEnvironment(
        file = file,
        values = values,
        removed = removed,
    )
}

/** A value on one line, as server.env holds it. */
internal fun String.clean(): String = trim().filterNot { it == '\n' || it == '\r' }
