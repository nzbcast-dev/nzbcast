package nzbcast.server.settings.testing

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Saved block Usenet server account reference identified by 1-based [slot]. */
@Serializable
@SerialName("block")
internal data class SavedBlockUsenetAccount(
    val slot: Int,
) : SavedUsenetAccount
