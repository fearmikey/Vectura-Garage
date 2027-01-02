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
 * MIGRATION_53_54 on desktop SQLite: the real v53 schema gets receipt attachments on fill-ups (discussion
 * #191), matching the v54 schema Room exported; existing fill-ups have none.
 */
class FuelAttachmentsMigrationTest {
    private lateinit var dir: File
    private lateinit var db: Connection

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("fuel-attachments-migration").toFile()
        db = DriverManager.getConnection("jdbc:sqlite:${File(dir, "garage.db").path}")
        exec("PRAGMA foreign_keys = ON")
        createStatements(schema(53)).forEach(::exec)
        SyncSchema.setup(53).forEach(::exec)
        exec("INSERT INTO vehicles (id, vin, make, model, trim) VALUES (1, '', 'Toyota', 'Tacoma', '')")
        exec(
            "INSERT INTO fuel_records (id, vehicleId, date, mileage, gallons, totalCost, pricePerGallon, isFullTank, notes) " +
                "VALUES (10, 1, 1000, 52000, 15.2, 53.2, 3.5, 1, 'Highway')",
        )
        exec("PRAGMA user_version = 53")
    }

    @After
    fun tearDown() {
        if (!db.isClosed) db.close()
        dir.deleteRecursively()
    }

    @Test
    fun `migration adds the lists as in the exported v54 schema and keeps existing rows`() {
        MIGRATION_53_54_STATEMENTS.forEach(::exec)
        val expected = createStatements(schema(54).entity("fuel_records")).first()
        val reference = DriverManager.getConnection("jdbc:sqlite::memory:").use { ref ->
            ref.createStatement().use { it.execute(expected) }
            columns(ref, "fuel_records")
        }
        assertEquals(reference, columns(db, "fuel_records"))
        assertEquals("[][]", string("SELECT attachments || lubeLoggerFileLocations FROM fuel_records WHERE id = 10"))
        assertEquals("Highway", string("SELECT notes FROM fuel_records WHERE id = 10"))
    }

    @Test
    fun `migration is registered and the database is at least on v54`() {
        assertTrue(GARAGE_DATABASE_VERSION >= 54)
        assertTrue(ALL_MANUAL_MIGRATIONS.any { it === MIGRATION_53_54 && it.startVersion == 53 && it.endVersion == 54 })
    }

    @Test
    fun `adding a receipt stamps updatedAt and queues the row for sync`() {
        MIGRATION_53_54_STATEMENTS.forEach(::exec)
        exec("UPDATE fuel_records SET updatedAt = 1 WHERE id = 10")
        exec("DELETE FROM sync_outbox")
        exec("UPDATE fuel_records SET attachments = '[{\"filename\":\"a.jpg\"}]' WHERE id = 10")
        assertTrue(long("SELECT updatedAt FROM fuel_records WHERE id = 10") > 1L)
        assertEquals(1L, long("SELECT COUNT(*) FROM sync_outbox WHERE tbl = 'fuel_records'"))
    }

    @Test
    fun `a synced phone reads every record again, one that never synced stays that way`() {
        MIGRATION_53_54_STATEMENTS.forEach(::exec)
        assertEquals(0L, long("SELECT COUNT(*) FROM sync_state WHERE k = 'cursor'"))
        exec("INSERT INTO sync_state (k, v) VALUES ('cursor', '42')")
        exec(MIGRATION_53_54_STATEMENTS.last())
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
