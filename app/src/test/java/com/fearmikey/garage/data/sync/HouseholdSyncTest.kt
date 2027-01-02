package com.fearmikey.garage.data.sync

import com.fearmikey.garage.data.local.SyncSchema
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A household garage next to the phone's own (Vectura-Garage-Server#105) on a real (desktop) SQLite:
 * one garage's rows are never sent to, overwritten by or removed with another one's.
 */
class HouseholdSyncTest {
    private val db = JdbcSupportDatabase.create()
    private val engine = db.engine()

    private fun vehicle(uuid: String, make: String, updatedAt: Long = 1_000, photo: String? = null) = RemoteRecord(
        "vehicles", uuid, updatedAt, null,
        JsonObject().apply { addProperty("make", make); addProperty("model", ""); addProperty("vin", ""); addProperty("trim", ""); photo?.let { addProperty("imageUri", it) } },
    )

    private fun fuel(uuid: String, vehicle: String, notes: String = "", updatedAt: Long = 1_000) = RemoteRecord(
        "fuel_records", uuid, updatedAt, null,
        JsonObject().apply { addProperty("vehicleUuid", vehicle); addProperty("date", 5); addProperty("mileage", 100.0); addProperty("notes", notes) },
    )

    private fun page(vararg r: RemoteRecord, next: Long = 7) = { _: Long -> ChangesPage(r.toList(), next, more = false) }

    @Before
    fun setUp() {
        engine.saveHousehold(RemoteGarage(H, "Smith household", "editor", main = false, currency = "EUR"))
        engine.setHouseholdEnabled(H, true)
        engine.pull(page(vehicle("own", "Mazda", photo = "own.jpg"), fuel("own-fuel", "own"), next = 3))
        engine.pull(H, page(vehicle("house", "Kia", photo = "house.jpg"), fuel("house-fuel", "house"), next = 9))
    }

    private fun keys(records: List<OutgoingRecord>) = records.map { it.uuid }.toSet()
    private fun count(table: String) = db.long("SELECT COUNT(*) FROM $table")

    @Test
    fun `each garage has its own vehicles and cursor`() {
        assertEquals(0L, db.long("SELECT garageId FROM vehicles WHERE uuid = 'own'"))
        assertEquals(H, db.long("SELECT garageId FROM vehicles WHERE uuid = 'house'"))
        assertEquals(3L, engine.cursor())
        assertEquals(9L, engine.cursor(H))
        assertEquals(setOf("own.jpg"), engine.referencedFiles())
        assertEquals(setOf("house.jpg"), engine.referencedFiles(garage = H))
        assertEquals(0, engine.pendingCount())
    }

    @Test
    fun `an edit goes only to the garage of its vehicle and the garage never travels`() {
        db.execSQL("UPDATE vehicles SET trim = 'LX'")
        db.execSQL("UPDATE fuel_records SET notes = 'edited'")
        assertEquals(setOf("own", "own-fuel"), keys(engine.collectOutbox()))
        val house = engine.collectOutbox(garage = H)
        assertEquals(setOf("house", "house-fuel"), keys(house))
        assertFalse(house.any { it.fields.has("garageId") })
        assertEquals(2, engine.pendingCount(H))
        engine.markPushed(house)
        assertEquals(0, engine.pendingCount(H))
        assertEquals(2, engine.pendingCount(0))
    }

    @Test
    fun `deleting a household vehicle sends its deletes only to the household`() {
        db.execSQL("DELETE FROM vehicles WHERE uuid = 'house'")
        assertEquals(0L, db.long("SELECT COUNT(*) FROM fuel_records WHERE uuid = 'house-fuel'"))
        assertTrue(engine.collectOutbox().isEmpty())
        val deletes = engine.collectOutbox(garage = H)
        assertEquals(setOf("house", "house-fuel"), keys(deletes))
        assertTrue(deletes.all { it.deletedAt != null })
        // Nor does the phone's own first full push carry them.
        assertEquals(setOf("own", "own-fuel"), keys(engine.collectAll()))
        engine.markPushed(deletes)
        assertEquals(0L, count("sync_household_deletes"))
        assertEquals(0L, count("sync_tombstones"))
        assertEquals(0L, db.long("SELECT COUNT(*) FROM sync_state WHERE k = 'deleting_garage'"))
    }

    @Test
    fun `deleting vehicles of both garages at once keeps them apart`() {
        db.execSQL("DELETE FROM vehicles")
        assertEquals(setOf("own", "own-fuel"), keys(engine.collectOutbox()))
        assertEquals(setOf("house", "house-fuel"), keys(engine.collectOutbox(garage = H)))
    }

    @Test
    fun `a single record deleted in a household goes there too`() {
        db.execSQL("DELETE FROM fuel_records")
        assertEquals(setOf("own-fuel"), keys(engine.collectOutbox()))
        assertEquals(setOf("house-fuel"), keys(engine.collectOutbox(garage = H)))
    }

    @Test
    fun `it also works with recursive triggers on`() {
        db.execSQL("PRAGMA recursive_triggers = ON")
        db.execSQL("UPDATE vehicles SET trim = 'LX'")
        db.execSQL("DELETE FROM vehicles WHERE uuid = 'house'")
        assertEquals(setOf("own"), keys(engine.collectOutbox()))
        assertEquals(setOf("house", "house-fuel"), keys(engine.collectOutbox(garage = H)))
    }

    @Test
    fun `replacing the phone's own data leaves the household and its unsent changes`() {
        db.execSQL("UPDATE vehicles SET trim = 'LX'")
        engine.wipeForReplace()
        assertEquals(listOf("house"), db.rows("vehicles").map { it["uuid"] })
        assertEquals(listOf("house-fuel"), db.rows("fuel_records").map { it["uuid"] })
        assertNull(engine.cursor())
        assertEquals(9L, engine.cursor(H))
        assertEquals(setOf("house"), keys(engine.collectOutbox(garage = H)))
        assertTrue(engine.collectOutbox().isEmpty())
        assertTrue(engine.isEmpty())
    }

    @Test
    fun `replacing or removing a household leaves the phone's own data and its unsent changes`() {
        db.execSQL("UPDATE vehicles SET trim = 'LX'")
        db.execSQL("DELETE FROM fuel_records")
        engine.wipeForReplace(H)
        assertNull(engine.cursor(H))
        assertEquals(1, engine.households().size)
        engine.removeHousehold(H)
        assertEquals(listOf("own"), db.rows("vehicles").map { it["uuid"] })
        assertEquals(3L, engine.cursor())
        assertEquals(setOf("own", "own-fuel"), keys(engine.collectOutbox()))
        assertEquals("only the own tombstone is left", 1L, count("sync_tombstones"))
        assertEquals(2L, count("sync_outbox"))
        assertTrue(engine.households().isEmpty())
    }

    @Test
    fun `the first full push of the own garage keeps the household's changes queued`() {
        db.execSQL("UPDATE vehicles SET trim = 'LX'")
        db.execSQL("DELETE FROM fuel_records WHERE uuid = 'house-fuel'")
        engine.clearOutboxUpTo(engine.maxOutboxSeq())
        assertEquals(0, engine.pendingCount(0))
        assertEquals(setOf("house", "house-fuel"), keys(engine.collectOutbox(garage = H)))
    }

    @Test
    fun `a record the phone has in another garage is left alone and read again later`() {
        // The same car is in both garages on the server (a phone was once paired with each).
        val r = engine.pull(H, page(vehicle("own", "Changed in the household", updatedAt = 9_000), fuel("own-fuel", "own", "household", 9_000), fuel("new", "own", updatedAt = 9_000), RemoteRecord("fuel_records", "own-fuel", 9_500, 9_500, JsonObject()), next = 12))
        assertEquals(4, r.otherGarage)
        assertEquals(0, r.orphans)
        assertEquals("Mazda", db.str("SELECT make FROM vehicles WHERE uuid = 'own'"))
        assertEquals(1L, db.long("SELECT COUNT(*) FROM fuel_records WHERE uuid = 'own-fuel'"))
        assertEquals(0L, db.long("SELECT COUNT(*) FROM fuel_records WHERE uuid = 'new'"))
        assertEquals(12L, engine.cursor(H))
        // Once the own garage no longer holds it, the household is read from the start.
        engine.wipeForReplace()
        assertEquals(0L, engine.cursor(H))
    }

    @Test
    fun `an edit never moves a vehicle to another garage`() {
        db.execSQL("UPDATE vehicles SET garageId = 0, trim = 'LX' WHERE uuid = 'house'")
        assertEquals(H, db.long("SELECT garageId FROM vehicles WHERE uuid = 'house'"))
        assertEquals("LX", db.str("SELECT trim FROM vehicles WHERE uuid = 'house'"))
        db.execSQL("UPDATE vehicles SET garageId = $H WHERE uuid = 'own'")
        assertEquals(0L, db.long("SELECT garageId FROM vehicles WHERE uuid = 'own'"))
    }

    @Test
    fun `a household this person may only view can't be changed on the phone`() {
        engine.saveHousehold(RemoteGarage(H, "Smith household", "viewer", main = false, currency = "EUR"))
        val house = db.long("SELECT id FROM vehicles WHERE uuid = 'house'")
        val before = db.rows("vehicles") to db.rows("fuel_records")
        db.execSQL("UPDATE vehicles SET trim = 'LX' WHERE uuid = 'house'")
        db.execSQL("UPDATE fuel_records SET notes = 'x' WHERE uuid = 'house-fuel'")
        db.execSQL("INSERT INTO vehicle_notes (vehicleId, title, content, category, lastUpdated) VALUES ($house, 'n', '', '', 1)")
        db.execSQL("DELETE FROM fuel_records WHERE uuid = 'house-fuel'")
        db.execSQL("DELETE FROM vehicles WHERE uuid = 'house'")
        assertEquals(before, db.rows("vehicles") to db.rows("fuel_records"))
        assertEquals(0L, count("vehicle_notes"))
        assertEquals(0, engine.pendingCount())
        // The sync itself still writes it, and the phone's own garage is as editable as ever.
        engine.pull(H, page(vehicle("house", "Kia Niro", updatedAt = 5_000), next = 10))
        assertEquals("Kia Niro", db.str("SELECT make FROM vehicles WHERE uuid = 'house'"))
        db.execSQL("UPDATE vehicles SET trim = 'LX'")
        assertEquals(setOf("own"), keys(engine.collectOutbox()))
        assertEquals(0, engine.pendingCount(H))
    }

    @Test
    fun `deleting all data also removes a household this person may only view`() {
        engine.saveHousehold(RemoteGarage(H, "Smith household", "viewer", main = false, currency = "EUR"))
        db.execSQL(SyncSchema.BEFORE_CLEARING_ALL)
        // Room's clearAllTables deletes parents first and sync_garages last.
        for (t in SyncSchema.TABLES) db.execSQL("DELETE FROM `${t.name}`")
        assertEquals(0L, count("vehicles"))
        assertEquals(0L, count("fuel_records"))
    }

    @Test
    fun `connecting to another own garage starts over instead of mixing the two`() {
        engine.noteOwnGarage(null)
        engine.noteOwnGarage(1)
        engine.noteOwnGarage(1)
        assertEquals("the first time only notes it", 3L, engine.cursor())
        assertFalse(engine.ownGarageChanged())
        engine.noteOwnGarage(2)
        assertNull(engine.cursor())
        assertEquals(9L, engine.cursor(H))
        engine.noteOwnGarage(2)
        assertTrue("remembered until the first sync is done, however often it is tried", engine.ownGarageChanged())
        engine.setCursor(5)
        engine.forgetOwnGarageChange()
        engine.noteOwnGarage(2)
        assertEquals(5L, engine.cursor())
        assertFalse(engine.ownGarageChanged())
    }

    @Test
    fun `data from another garage never goes to an empty one without asking`() {
        fun step(choice: FirstSyncChoice?, nothingThere: Boolean, allKnown: Boolean, otherGarage: Boolean) = SyncMerge.firstSyncStep(choice, nothingThere, allKnown, otherGarage)
        assertEquals(FirstSyncStep.ASK, step(null, nothingThere = true, allKnown = false, otherGarage = true))
        assertEquals(FirstSyncStep.PUSH, step(FirstSyncChoice.MERGE, nothingThere = true, allKnown = false, otherGarage = true))
        assertEquals(FirstSyncStep.REPLACE, step(FirstSyncChoice.REPLACE, nothingThere = true, allKnown = false, otherGarage = true))
        // The same garage as always, or the first one ever: as before.
        assertEquals(FirstSyncStep.PUSH, step(null, nothingThere = true, allKnown = false, otherGarage = false))
        assertEquals(FirstSyncStep.PUSH, step(FirstSyncChoice.REPLACE, nothingThere = true, allKnown = false, otherGarage = false))
        assertEquals(FirstSyncStep.ASK, step(null, nothingThere = false, allKnown = false, otherGarage = false))
        assertEquals(FirstSyncStep.MERGE, step(null, nothingThere = false, allKnown = true, otherGarage = false))
        assertEquals(FirstSyncStep.MERGE, step(FirstSyncChoice.MERGE, nothingThere = false, allKnown = false, otherGarage = true))
        assertEquals(FirstSyncStep.REPLACE, step(FirstSyncChoice.REPLACE, nothingThere = false, allKnown = true, otherGarage = false))
    }

    @Test
    fun `a new vehicle belongs to the phone's own garage`() {
        db.execSQL("INSERT INTO vehicles (vin, make, model, trim) VALUES ('', 'Ford', '', '')")
        assertEquals("Ford", engine.collectOutbox().single().fields.get("make").asString)
        assertTrue(engine.collectOutbox(garage = H).isEmpty())
    }

    @Test
    fun `a household's custom task names stay out of the phone's list`() {
        val task = RemoteRecord("custom_tasks", "t1", 1_000, null, JsonObject().apply { addProperty("name", "Van check"); addProperty("category", "OTHER") })
        engine.pull(H, page(task, next = 10))
        assertEquals(0L, count("custom_tasks"))
        engine.pull(page(task, next = 4))
        assertEquals(1L, count("custom_tasks"))
        assertTrue("the phone's own names never go to a household", engine.collectOutbox(garage = H).isEmpty())
    }

    @Test
    fun `the household list keeps the switch and starts off`() {
        engine.saveHousehold(RemoteGarage(H, "Renamed", "viewer", main = false, currency = "USD"))
        engine.saveHousehold(RemoteGarage(6, "Club", "owner", main = false, currency = "USD"))
        val (club, smith) = engine.households()
        assertEquals("Renamed" to true, smith.name to smith.enabled)
        assertFalse(smith.canEdit)
        assertEquals(9L, smith.cursor)
        assertFalse(club.enabled)
        assertTrue(club.canEdit)
        assertNull(club.cursor)
    }

    @Test
    fun `a backup has no trace of a household's data and keeps the phone's own unsent changes`() {
        db.execSQL("UPDATE vehicles SET trim = 'LX'")
        db.execSQL("DELETE FROM fuel_records")
        SyncSchema.STRIP_HOUSEHOLDS.forEach(db::execSQL)
        assertEquals(listOf("own"), db.rows("vehicles").map { it["uuid"] })
        assertEquals(setOf("own", "own-fuel"), db.rows("sync_outbox").map { it["uuid"] }.toSet())
        assertEquals(listOf("own-fuel"), db.rows("sync_tombstones").map { it["uuid"] })
        assertEquals(0L, count("sync_household_deletes"))
        assertEquals(0L, db.long("SELECT COUNT(*) FROM sync_state WHERE k = 'applying'"))
        // The restored phone keeps its own cursor and pulls the household from the start.
        assertEquals(3L, engine.cursor())
        assertNull(engine.cursor(H))
        assertTrue(engine.households().single().enabled)
    }

    private companion object {
        const val H = 4L
    }
}
