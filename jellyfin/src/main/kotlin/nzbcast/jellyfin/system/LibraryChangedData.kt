package nzbcast.jellyfin.system

import kotlinx.serialization.Serializable

/** Empty `LibraryChanged` payload telling clients to refresh their cached views. */
@Serializable
internal data class LibraryChangedData(
    val itemsAdded: List<String> = emptyList(),
    val itemsRemoved: List<String> = emptyList(),
    val itemsUpdated: List<String> = emptyList(),
    val foldersAddedTo: List<String> = emptyList(),
    val foldersRemovedFrom: List<String> = emptyList(),
    val collectionFolders: List<String> = emptyList(),
)
