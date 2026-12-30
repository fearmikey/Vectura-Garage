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
 * MIGRATION_52_53 on desktop SQLite: the real v52 schema gets the measured tire pressures (discussion
 * #188), matching the v53 schema Room exported; existing records have none.
 */
class TirePressureMigrationTest {
    private lateinit var dir: File
    private lateinit var db: Connection

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("tire-pressure-migration").toFile()
        db = DriverManager.getConnection("jdbc:sqlite:${File(dir, "garage.db").path}")
        exec("PRAGMA foreign_keys = ON")
        createStatements(schema(52)).forEach(::exec)
        SyncSchema.setup(52).forEach(::exec)
        exec("INSERT INTO vehicles (id, vin, make, model, trim) VALUES (1, '', 'Toyota', 'Tacoma', '')")
        exec(
            "INSERT INTO maintenance_records (id, vehicleId, date, mileage, description, cost, category, taskName, shop) " +
                "VALUES (10, 1, 1000, 52000, 'Rotation', 25, 'TIRES', 'Rotation and Balance', 'Tire Barn')",
        )
        exec("PRAGMA user_version = 52")
    }

    @After
    fun tearDown() {
        if (!db.isClosed) db.close()
        dir.deleteRecursively()
    }

    @Test
    fun `migration adds the pressures as in the exported v53 schema and keeps existing rows`() {
        MIGRATION_52_53_STATEMENTS.forEach(::exec)
        val expected = createStatements(schema(53).entity("maintenance_records")).first()
        val reference = DriverManager.getConnection("jdbc:sqlite::memory:").use { ref ->
            ref.createStatement().use { it.execute(expected) }
            columns(ref, "maintenance_records")
        }
        assertEquals(reference, columns(db, "maintenance_records"))
        assertEquals("", string("SELECT tirePressureFront || tirePressureRear FROM maintenance_records WHERE id = 10"))
        assertEquals("Tire Barn", string("SELECT shop FROM maintenance_records WHERE id = 10"))
    }

    @Test
    fun `migration is registered and the database is at least on v53`() {
        assertTrue(GARAGE_DATABASE_VERSION >= 53)
        assertTrue(ALL_MANUAL_MIGRATIONS.any { it === MIGRATION_52_53 && it.startVersion == 52 && it.endVersion == 53 })
    }

    @Test
    fun `changing a pressure stamps updatedAt and queues the row for sync`() {
        MIGRATION_52_53_STATEMENTS.forEach(::exec)
        exec("UPDATE maintenance_records SET updatedAt = 1 WHERE id = 10")
        exec("DELETE FROM sync_outbox")
        exec("UPDATE maintenance_records SET tirePressureFront = '35 PSI' WHERE id = 10")
        assertTrue(long("SELECT updatedAt FROM maintenance_records WHERE id = 10") > 1L)
        assertEquals(1L, long("SELECT COUNT(*) FROM sync_outbox WHERE tbl = 'maintenance_records'"))
    }

    @Test
    fun `a synced phone reads every record again, one that never synced stays that way`() {
        MIGRATION_52_53_STATEMENTS.forEach(::exec)
        assertEquals(0L, long("SELECT COUNT(*) FROM sync_state WHERE k = 'cursor'"))
        exec("INSERT INTO sync_state (k, v) VALUES ('cursor', '42')")
        exec(MIGRATION_52_53_STATEMENTS.last())
        assertEquals("0", string("SELECT v FROM sync_state WHERE k = 'cursor'"))
    }

    private fun string(sql: String): String =
        db.createStatement().use { s -> s.executeQuery(sql).use { it.next(); it.getString(1) } }

    private fun exec(sql: String) {
        db.createStatement().use { it.execute(sql) }
    }

    private fun long(sql: String): Long =
        db.createStatement().use { s -> s.executeQuery(sql).use { it.next(); it.getLong(1) } }

    /** name -> (type, notNull, default) of [table]. */
    private fun columns(conn: Connection, table: String): Map<String, Triple<String, Boolean, String?>> =
        conn.createStatement().use { s ->
            s.executeQuery("PRAGMA table_info(`$table`)").use { rs ->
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
