package com.fearmikey.garage.data.local

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.sql.Connection
import java.sql.DriverManager

/**
 * MIGRATION_50_51 on desktop SQLite: the real v50 schema gets `vehicles.batteryVoltageTable` (issue #168),
 * matching the v51 schema Room exported; existing vehicles (and old backups) get an empty table, the sync
 * triggers stamp and queue a changed table, and a synced phone pulls everything once more.
 */
class VoltageTableMigrationTest {
    private lateinit var dir: File
    private lateinit var db: Connection

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("voltage-table-migration").toFile()
        db = DriverManager.getConnection("jdbc:sqlite:${File(dir, "garage.db").path}")
        exec("PRAGMA foreign_keys = ON")
        createStatements(schema(50)).forEach(::exec)
        SyncSchema.setup(50).forEach(::exec)
        exec("INSERT INTO vehicles (id, vin, make, model, trim, hiddenTabs) VALUES (1, '', 'Xiaomi', 'Scooter', '', 'MODS')")
        exec("DELETE FROM sync_outbox")
        exec("PRAGMA user_version = 50")
    }

    @After
    fun tearDown() {
        if (!db.isClosed) db.close()
        dir.deleteRecursively()
    }

    @Test
    fun `migration adds the table column as in the exported v51 schema and keeps existing vehicles`() {
        MIGRATION_50_51_STATEMENTS.forEach(::exec)

        val expected = createStatements(schema(51).entity("vehicles")).first()
        val reference = DriverManager.getConnection("jdbc:sqlite::memory:").use { ref ->
            ref.createStatement().use { it.execute(expected) }
            columns(ref)
        }
        assertEquals(reference, columns(db))
        assertEquals("[]", string("SELECT batteryVoltageTable FROM vehicles WHERE id = 1"))
        assertEquals("MODS", string("SELECT hiddenTabs FROM vehicles WHERE id = 1"))
        assertEquals("the migration itself is no edit to sync", 0L, long("SELECT COUNT(*) FROM sync_outbox"))
    }

    @Test
    fun `migration is registered and the database is at least on v51`() {
        assertTrue(GARAGE_DATABASE_VERSION >= 51)
        assertTrue(ALL_MANUAL_MIGRATIONS.any { it === MIGRATION_50_51 && it.startVersion == 50 && it.endVersion == 51 })
    }

    @Test
    fun `changing the table stamps updatedAt and queues the vehicle for sync`() {
        MIGRATION_50_51_STATEMENTS.forEach(::exec)
        exec("UPDATE vehicles SET updatedAt = 1 WHERE id = 1")
        exec("DELETE FROM sync_outbox")
        exec("UPDATE vehicles SET batteryVoltageTable = '[{\"volts\":46.0,\"percent\":0}]' WHERE id = 1")
        assertTrue(long("SELECT updatedAt FROM vehicles WHERE id = 1") > 1L)
        assertEquals(1L, long("SELECT COUNT(*) FROM sync_outbox WHERE tbl = 'vehicles'"))
    }

    @Test
    fun `a synced phone pulls from the start once`() {
        exec("INSERT INTO sync_state (k, v) VALUES ('cursor', '420'), ('cleared', '1')")
        MIGRATION_50_51_STATEMENTS.forEach(::exec)
        assertEquals("0", string("SELECT v FROM sync_state WHERE k = 'cursor'"))
        assertEquals("1", string("SELECT v FROM sync_state WHERE k = 'cleared'"))
    }

    @Test
    fun `a phone that never synced gets no cursor, so its first sync stays a first sync`() {
        MIGRATION_50_51_STATEMENTS.forEach(::exec)
        assertEquals(0L, long("SELECT COUNT(*) FROM sync_state"))
    }

    private fun string(sql: String): String =
        db.createStatement().use { s -> s.executeQuery(sql).use { it.next(); it.getString(1) } }

    private fun exec(sql: String) {
        db.createStatement().use { it.execute(sql) }
    }

    private fun long(sql: String): Long =
        db.createStatement().use { s -> s.executeQuery(sql).use { it.next(); it.getLong(1) } }

    /** name -> (type, notNull, default) of vehicles. */
    private fun columns(conn: Connection): Map<String, Triple<String, Boolean, String?>> =
        conn.createStatement().use { s ->
            s.executeQuery("PRAGMA table_info(`vehicles`)").use { rs ->
                buildMap {
                    while (rs.next()) put(rs.getString("name"), Triple(rs.getString("type"), rs.getInt("notnull") == 1, rs.getString("dflt_value")))
                }
            }
        }

    private fun schema(version: Int): JsonObject {
        val file = File("schemas/com.fearmikey.garage.data.local.GarageDatabase/$version.json")
        return JsonParser.parseString(file.readText()).asJsonObject.getAsJsonObject("database")
    }

    private fun JsonObject.entity(table: String): JsonObject {
        val match = getAsJsonArray("entities").map { it.asJsonObject }.first { it.get("tableName").asString == table }
        return JsonObject().apply { add("entities", com.google.gson.JsonArray().apply { add(match) }) }
    }

    private fun createStatements(schema: JsonObject): List<String> =
        schema.getAsJsonArray("entities").flatMap { e ->
            val entity = e.asJsonObject
            val indices = entity.getAsJsonArray("indices")?.map { it.asJsonObject.get("createSql").asString }.orEmpty()
            (listOf(entity.get("createSql").asString) + indices).map { it.replace("\${TABLE_NAME}", entity.get("tableName").asString) }
        }
}
