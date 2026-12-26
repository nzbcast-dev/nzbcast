package nzbcast.jellyfin.client

import kotlinx.serialization.Serializable
import nzbcast.jellyfin.items.LibraryViewItem
import nzbcast.jellyfin.items.types.CollectionType

/** A library entry returned by `/Library/VirtualFolders`. */
@Serializable
internal data class VirtualFolderInfo(
    val name: String,
    val locations: List<String> = emptyList(),
    val collectionType: CollectionType,
    val itemId: String,
)

internal fun LibraryViewItem.toVirtualFolderInfo(): VirtualFolderInfo = VirtualFolderInfo(
    name = name,
    collectionType = collectionType,
    itemId = id,
)
