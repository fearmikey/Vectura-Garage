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
 * MIGRATION_54_55 on desktop SQLite: household garages (Vectura-Garage-Server#105). A phone that syncs already goes
 * on with the same vehicles, unsent changes and cursor.
 */
class HouseholdGaragesMigrationTest {
    private lateinit var dir: File
    private lateinit var db: Connection

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("household-migration").toFile()
        db = DriverManager.getConnection("jdbc:sqlite:${File(dir, "garage.db").path}")
        exec("PRAGMA foreign_keys = ON")
        createStatements(schema(54)).forEach(::exec)
        SyncSchema.setup(54).forEach(::exec)
        exec("INSERT INTO vehicles (id, vin, make, model, trim) VALUES (1, '', 'Toyota', 'Tacoma', '')")
        exec(
            "INSERT INTO fuel_records (id, vehicleId, date, mileage, gallons, totalCost, pricePerGallon, isFullTank, notes) " +
                "VALUES (10, 1, 1000, 52000, 15.2, 53.2, 3.5, 1, 'Highway')",
        )
        exec("PRAGMA user_version = 54")
    }

    @After
    fun tearDown() {
        if (!db.isClosed) db.close()
        dir.deleteRecursively()
    }

    @Test
    fun `migration matches the exported v55 schema`() {
        MIGRATION_54_55_STATEMENTS.forEach(::exec)
        for (table in listOf("vehicles", "sync_garages")) {
            val reference = DriverManager.getConnection("jdbc:sqlite::memory:").use { ref ->
                ref.createStatement().use { it.execute(createStatements(schema(55).entity(table)).first()) }
                columns(ref, table)
            }
            assertEquals(table, reference, columns(db, table))
        }
        assertTrue(GARAGE_DATABASE_VERSION >= 55)
        assertTrue(ALL_MANUAL_MIGRATIONS.any { it === MIGRATION_54_55 && it.startVersion == 54 && it.endVersion == 55 })
    }

    @Test
    fun `a phone that syncs keeps its vehicles, unsent changes and cursor`() {
        exec("INSERT INTO sync_state (k, v) VALUES ('cursor', '42')")
        exec("DELETE FROM sync_outbox")
        exec("UPDATE fuel_records SET notes = 'unsent' WHERE id = 10")
        val before = string("SELECT uuid || updatedAt FROM vehicles WHERE id = 1")
        MIGRATION_54_55_STATEMENTS.forEach(::exec)
        assertEquals(before, string("SELECT uuid || updatedAt FROM vehicles WHERE id = 1"))
        assertEquals(0L, long("SELECT garageId FROM vehicles WHERE id = 1"))
        assertEquals("42", string("SELECT v FROM sync_state WHERE k = 'cursor'"))
        assertEquals("fuel_records", string("SELECT group_concat(tbl) FROM sync_outbox"))
        assertEquals(0L, long("SELECT COUNT(*) FROM sync_garages"))
    }

    @Test
    fun `the new triggers note the household of a deleted vehicle and its records`() {
        MIGRATION_54_55_STATEMENTS.forEach(::exec)
        exec("INSERT INTO sync_state (k, v) VALUES ('applying', '1')")
        exec("UPDATE vehicles SET garageId = 7 WHERE id = 1")
        exec("DELETE FROM sync_state WHERE k = 'applying'")
        exec("DELETE FROM vehicles WHERE id = 1")
        assertEquals(2L, long("SELECT COUNT(*) FROM sync_household_deletes WHERE garageId = 7"))
    }

    @Test
    fun `reading everything again covers the households that were pulled`() {
        MIGRATION_54_55_STATEMENTS.forEach(::exec)
        exec("INSERT INTO sync_state (k, v) VALUES ('cursor', '42')")
        exec("INSERT INTO sync_garages (id, name, role, `cursor`) VALUES (4, 'A', 'editor', 9), (5, 'B', 'editor', NULL)")
        SyncSchema.REREAD_EVERYTHING.forEach(::exec)
        assertEquals("0", string("SELECT v FROM sync_state WHERE k = 'cursor'"))
        assertEquals("0,none", string("SELECT group_concat(COALESCE(`cursor`, 'none')) FROM (SELECT `cursor` FROM sync_garages ORDER BY id)"))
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
