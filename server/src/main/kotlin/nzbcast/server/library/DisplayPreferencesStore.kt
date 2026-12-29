package nzbcast.server.library

import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.upsert

/** Stores opaque frontend preference JSON blobs in SQLite, keyed by normalized `(id, client)`. */
class DisplayPreferencesStore(
    private val database: Database,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    suspend fun get(
        id: String,
        client: String,
    ): String? {
        val normalizedId = id.normalizeKey()
        if (normalizedId.isEmpty()) return null

        return read(
            id = normalizedId,
            client = displayClientKey(client),
        )
    }

    suspend fun save(
        id: String,
        client: String,
        payload: String,
    ) {
        val normalizedId = id.normalizeKey()
        if (normalizedId.isEmpty()) return

        write(
            id = normalizedId,
            client = displayClientKey(client),
            payload = payload,
        )
    }

    suspend fun getUserConfiguration(): String? = read(
        id = USER_CONFIG_ID,
        client = USER_CONFIG_CLIENT,
    )

    suspend fun saveUserConfiguration(payload: String) = write(
        id = USER_CONFIG_ID,
        client = USER_CONFIG_CLIENT,
        payload = payload,
    )

    private suspend fun read(
        id: String,
        client: String,
    ): String? = database.query {
        DisplayPreferencesTable
            .selectAll()
            .where {
                (DisplayPreferencesTable.id eq id) and
                    (DisplayPreferencesTable.client eq client)
            }
            .singleOrNull()
            ?.get(DisplayPreferencesTable.payload)
    }

    private suspend fun write(
        id: String,
        client: String,
        payload: String,
    ) {
        database.query {
            DisplayPreferencesTable.upsert {
                it[DisplayPreferencesTable.id] = id
                it[DisplayPreferencesTable.client] = client
                it[DisplayPreferencesTable.payload] = payload
                it[updatedAt] = clock()
            }
            Unit
        }
    }
}

private const val DISPLAY_CLIENT_PREFIX = "client:"
private const val USER_CONFIG_ID = "user-configuration"
private const val USER_CONFIG_CLIENT = "system"

private fun displayClientKey(client: String): String = "$DISPLAY_CLIENT_PREFIX${client.normalizeKey()}"

private fun String.normalizeKey(): String = trim().lowercase()
