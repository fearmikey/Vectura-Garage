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
 * MIGRATION_49_50 on desktop SQLite: the real v49 schema gets `maintenance_records.shop` (discussion
 * #131), matching the v50 schema Room exported; existing records (and old backups) get an empty shop,
 * and the sync triggers still stamp and queue a changed shop for Garage Server.
 */
class MaintenanceShopMigrationTest {
    private lateinit var dir: File
    private lateinit var db: Connection

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("maintenance-shop-migration").toFile()
        db = DriverManager.getConnection("jdbc:sqlite:${File(dir, "garage.db").path}")
        exec("PRAGMA foreign_keys = ON")
        createStatements(schema(49)).forEach(::exec)
        SyncSchema.setup(49).forEach(::exec)
        exec("INSERT INTO vehicles (id, vin, make, model, trim) VALUES (1, '', 'Toyota', 'Tacoma', '')")
        exec(
            "INSERT INTO maintenance_records (id, vehicleId, date, mileage, description, cost, category, taskName, notes) " +
                "VALUES (10, 1, 1000, 52000, 'Oil change', 79.5, 'FLUIDS', 'Engine oil & filter', 'Used 5W-30')",
        )
        exec("PRAGMA user_version = 49")
    }

    @After
    fun tearDown() {
        if (!db.isClosed) db.close()
        dir.deleteRecursively()
    }

    @Test
    fun `migration adds shop as in the exported v50 schema and keeps existing rows`() {
        MIGRATION_49_50_STATEMENTS.forEach(::exec)

        val expected = createStatements(schema(50).entity("maintenance_records")).first()
        val reference = DriverManager.getConnection("jdbc:sqlite::memory:").use { ref ->
            ref.createStatement().use { it.execute(expected) }
            columns(ref)
        }
        assertEquals(reference, columns(db))
        assertEquals("", string("SELECT shop FROM maintenance_records WHERE id = 10"))
        assertEquals("Used 5W-30", string("SELECT notes FROM maintenance_records WHERE id = 10"))
        assertEquals("Engine oil & filter", string("SELECT taskName FROM maintenance_records WHERE id = 10"))

        // Rows written without the column (old backups restored through Room, older code paths) get the default.
        exec("INSERT INTO maintenance_records (vehicleId, date, mileage, description, cost, category) VALUES (1, 2000, 52300, 'Wipers', 20, 'OTHER')")
        assertEquals("", string("SELECT shop FROM maintenance_records WHERE mileage = 52300"))
    }

    @Test
    fun `migration is registered and the database is at least on v50`() {
        assertTrue(GARAGE_DATABASE_VERSION >= 50)
        assertTrue(ALL_MANUAL_MIGRATIONS.any { it === MIGRATION_49_50 && it.startVersion == 49 && it.endVersion == 50 })
    }

    @Test
    fun `changing the shop stamps updatedAt and queues the row for sync`() {
        MIGRATION_49_50_STATEMENTS.forEach(::exec)
        exec("DELETE FROM sync_outbox")
        exec("UPDATE maintenance_records SET updatedAt = 1 WHERE id = 10")
        exec("DELETE FROM sync_outbox")
        exec("UPDATE maintenance_records SET shop = 'Joe''s Garage' WHERE id = 10")
        assertTrue(long("SELECT updatedAt FROM maintenance_records WHERE id = 10") > 1L)
        assertEquals(1L, long("SELECT COUNT(*) FROM sync_outbox WHERE tbl = 'maintenance_records'"))
    }

    private fun string(sql: String): String =
        db.createStatement().use { s -> s.executeQuery(sql).use { it.next(); it.getString(1) } }

    private fun exec(sql: String) {
        db.createStatement().use { it.execute(sql) }
    }

    private fun long(sql: String): Long =
        db.createStatement().use { s -> s.executeQuery(sql).use { it.next(); it.getLong(1) } }

    /** name -> (type, notNull, default) of maintenance_records. */
    private fun columns(conn: Connection): Map<String, Triple<String, Boolean, String?>> =
        conn.createStatement().use { s ->
            s.executeQuery("PRAGMA table_info(`maintenance_records`)").use { rs ->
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
