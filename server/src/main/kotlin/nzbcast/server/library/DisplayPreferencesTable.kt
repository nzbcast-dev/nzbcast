package nzbcast.server.library

import org.jetbrains.exposed.v1.core.Table

/** Persisted frontend display and user-configuration preferences, keyed by (id, client). */
object DisplayPreferencesTable : Table("display_preferences") {
    val id = varchar("id", 128)
    val client = varchar("client", 128)
    val payload = text("payload")
    val updatedAt = long("updated_at")

    override val primaryKey = PrimaryKey(
        id,
        client,
    )
}
