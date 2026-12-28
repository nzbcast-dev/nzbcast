package nzbcast.server.sources

import java.util.concurrent.atomic.AtomicReference

/**
 * Live holder for [LanguagePreferences], updated in memory and persisted through [persist] without restarting the
 * server.
 */
class LanguagePreferencesStore(
    initial: LanguagePreferences,
    private val persist: (LanguagePreferences) -> Unit = {},
) {
    private val current = AtomicReference(initial)
    private val writeLock = Any()

    fun current(): LanguagePreferences = current.get()

    fun update(preferences: LanguagePreferences) {
        synchronized(writeLock) {
            persist(preferences)
            current.set(preferences)
        }
    }
}
