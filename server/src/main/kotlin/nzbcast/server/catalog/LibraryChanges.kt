package nzbcast.server.catalog

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Notifies connected frontends when the catalog's visible titles change (trending lists refreshed or playability
 * changed) so clients can refresh without restarting.
 */
class LibraryChanges {
    private val updates = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    val events: Flow<Unit> = updates.asSharedFlow()

    fun emit() {
        updates.tryEmit(Unit)
    }
}
