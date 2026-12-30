package com.fearmikey.garage.data.local

import com.fearmikey.garage.data.local.entity.FuelTank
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
 * MIGRATION_51_52 on desktop SQLite: the real v51 schema gets the second fuel tank (discussion #185),
 * matching the v52 schema Room exported; existing vehicles stay single-tank and existing fill-ups have
 * no tank recorded, which counts as the main tank.
 */
class SecondTankMigrationTest {
    private lateinit var dir: File
    private lateinit var db: Connection

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("second-tank-migration").toFile()
        db = DriverManager.getConnection("jdbc:sqlite:${File(dir, "garage.db").path}")
        exec("PRAGMA foreign_keys = ON")
        createStatements(schema(51)).forEach(::exec)
        SyncSchema.setup(51).forEach(::exec)
        exec("INSERT INTO vehicles (id, vin, make, model, trim) VALUES (1, '', 'Toyota', 'Tacoma', '')")
        exec(
            "INSERT INTO fuel_records (id, vehicleId, date, mileage, gallons, totalCost, pricePerGallon, isFullTank, missedFuelUp, notes) " +
                "VALUES (10, 1, 1000, 52000, 15.2, 53.2, 3.5, 1, 0, 'Costco')",
        )
        exec("PRAGMA user_version = 51")
    }

    @After
    fun tearDown() {
        if (!db.isClosed) db.close()
        dir.deleteRecursively()
    }

    @Test
    fun `migration adds the tank columns as in the exported v52 schema and keeps existing rows`() {
        MIGRATION_51_52_STATEMENTS.forEach(::exec)

        for (table in listOf("fuel_records", "vehicles")) {
            val expected = createStatements(schema(52).entity(table)).first()
            val reference = DriverManager.getConnection("jdbc:sqlite::memory:").use { ref ->
                ref.createStatement().use { it.execute(expected) }
                columns(ref, table)
            }
            assertEquals(reference, columns(db, table))
        }
        assertEquals(0L, long("SELECT hasSecondTank FROM vehicles WHERE id = 1"))
        assertEquals("", string("SELECT tank1Fuel || tank2Fuel FROM vehicles WHERE id = 1"))
        assertEquals(0L, long("SELECT tank FROM fuel_records WHERE id = 10"))
        assertEquals("Costco", string("SELECT notes FROM fuel_records WHERE id = 10"))
        assertEquals(FuelTank.MAIN, FuelTank.of(long("SELECT tank FROM fuel_records WHERE id = 10").toInt()))
    }

    @Test
    fun `migration is registered and the database is at least on v52`() {
        assertTrue(GARAGE_DATABASE_VERSION >= 52)
        assertTrue(ALL_MANUAL_MIGRATIONS.any { it === MIGRATION_51_52 && it.startVersion == 51 && it.endVersion == 52 })
    }

    @Test
    fun `changing a tank stamps updatedAt and queues the row for sync`() {
        MIGRATION_51_52_STATEMENTS.forEach(::exec)
        exec("UPDATE fuel_records SET updatedAt = 1 WHERE id = 10")
        exec("DELETE FROM sync_outbox")
        exec("UPDATE fuel_records SET tank = 2 WHERE id = 10")
        exec("UPDATE vehicles SET hasSecondTank = 1 WHERE id = 1")
        assertTrue(long("SELECT updatedAt FROM fuel_records WHERE id = 10") > 1L)
        assertEquals(2L, long("SELECT COUNT(*) FROM sync_outbox"))
    }

    @Test
    fun `a synced phone reads every record again, one that never synced stays that way`() {
        MIGRATION_51_52_STATEMENTS.forEach(::exec)
        assertEquals(0L, long("SELECT COUNT(*) FROM sync_state WHERE k = 'cursor'"))
        exec("INSERT INTO sync_state (k, v) VALUES ('cursor', '42')")
        exec(MIGRATION_51_52_STATEMENTS.last())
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
