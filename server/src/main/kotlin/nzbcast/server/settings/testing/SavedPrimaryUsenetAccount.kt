package nzbcast.server.settings.testing

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Saved primary Usenet server account reference. */
@Serializable
@SerialName("primary")
internal data object SavedPrimaryUsenetAccount : SavedUsenetAccount
