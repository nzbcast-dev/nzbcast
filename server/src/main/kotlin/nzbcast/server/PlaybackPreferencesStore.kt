package nzbcast.server

import nzbcast.server.sources.LanguagePreferences
import java.util.concurrent.atomic.AtomicReference

/**
 * Live holder for [LanguagePreferences] and [PlaybackBehavior], updated in memory and persisted atomically through
 * [persist] without restarting the server.
 */
class PlaybackPreferencesStore(
    initialLanguages: LanguagePreferences,
    initialBehavior: PlaybackBehavior = PlaybackBehavior(),
    private val persist: (LanguagePreferences, PlaybackBehavior) -> Unit = { _, _ -> },
) {
    data class Snapshot(
        val languages: LanguagePreferences,
        val behavior: PlaybackBehavior,
    )

    private val current = AtomicReference(
        Snapshot(
            languages = initialLanguages,
            behavior = initialBehavior,
        ),
    )
    private val writeLock = Any()

    fun current(): Snapshot = current.get()

    fun languages(): LanguagePreferences = current.get().languages

    fun behavior(): PlaybackBehavior = current.get().behavior

    fun update(
        languages: LanguagePreferences,
        behavior: PlaybackBehavior,
    ) {
        synchronized(writeLock) {
            persist(
                languages,
                behavior,
            )
            current.set(
                Snapshot(
                    languages = languages,
                    behavior = behavior,
                ),
            )
        }
    }
}
