package nzbcast.server.library

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.nio.file.Path
import java.sql.Connection
import kotlin.io.path.createDirectories

/** Server state (My List, progress, preferences, cached ratings, failed releases) lives in one SQLite file. */
object LibraryDatabase {
    /** Opens (creating if needed) the library at [file]. */
    fun open(file: Path): Database {
        file.parent.createDirectories()
        val database = Database.connect(
            url = "jdbc:sqlite:$file",
            driver = "org.sqlite.JDBC",
        )

        // Adds tables and columns introduced since the file was created; never drops anything.
        transaction(database) {
            val tables = arrayOf(
                MyListTable,
                ProgressTable,
                ContinueHiddenTable,
                FailedReleaseTable,
                UnavailableTable,
                PlayabilityTable,
                SeriesReleaseGroupTable,
                SeriesTrackSelectionTable,
                DisplayPreferencesTable,
                OmdbRatingsTable,
                BlockUsageTable,
            )
            SchemaUtils.create(*tables)
            SchemaUtils.addMissingColumnsStatements(*tables).forEach { exec(it) }
        }
        return database
    }

    /** Writes a consistent SQLite snapshot of [database] to [destination], which must not already exist. */
    suspend fun backupTo(
        database: Database,
        destination: Path,
    ): Unit = withContext(Dispatchers.IO) {
        destination.parent?.createDirectories()
        val exposedConnection = database.connector()
        try {
            val jdbcConnection = exposedConnection.connection as Connection
            jdbcConnection.prepareStatement(SQL_VACUUM_INTO).use { statement ->
                statement.setString(
                    1,
                    destination.toAbsolutePath().toString(),
                )
                statement.execute()
            }
        } finally {
            exposedConnection.close()
        }
    }
}

private const val SQL_VACUUM_INTO = "VACUUM INTO ?"

/** Runs [block] in a transaction, off the caller's thread. */
internal suspend fun <T> Database.query(block: () -> T): T = withContext(Dispatchers.IO) {
    transaction(this@query) { block() }
}
