package nzbcast.server.settings.testing

import kotlinx.serialization.Serializable

/** Saved NNTP account reference whose stored password should be reused during a connection test. */
@Serializable
internal sealed interface SavedUsenetAccount
