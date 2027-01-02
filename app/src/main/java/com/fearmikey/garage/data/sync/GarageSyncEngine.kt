package com.fearmikey.garage.data.sync

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.fearmikey.garage.data.local.SyncSchema
import com.fearmikey.garage.data.local.entity.SyncGarage
import com.google.gson.JsonObject

/** A row to push. [outboxSeq] is null for a first full push (nothing to clear). */
data class OutgoingRecord(
    val entity: String,
    val uuid: String,
    val updatedAt: Long,
    val deletedAt: Long?,
    val base: Long,
    val fields: JsonObject,
    val outboxSeq: Long?,
)

/** A row from the server. */
data class RemoteRecord(
    val entity: String,
    val uuid: String,
    val updatedAt: Long,
    val deletedAt: Long?,
    val fields: JsonObject,
)

/**
 * The database side of Garage Server sync: reads what to push (from the trigger-fed outbox, see
 * [SyncSchema]) and writes server data with the triggers switched off. Works on raw SQL with column
 * names from `PRAGMA table_info`, so it follows schema changes without code changes.
 *
 * Every call works on one garage: [OWN_GARAGE], this phone's own, or a household's id
 * (Vectura-Garage-Server#105). Rows of another garage are never sent, overwritten or deleted.
 */
class GarageSyncEngine(
    private val db: () -> SupportSQLiteDatabase,
    /**
     * Runs a block in a database transaction. The app passes Room's `runInTransaction`, so open
     * screens refresh after server data is written (raw SupportSQLite transactions don't notify
     * Room's InvalidationTracker).
     */
    private val inTransaction: (() -> Unit) -> Unit,
) {

    private val columnCache = HashMap<String, List<SyncWire.Column>>()

    fun columns(table: String): List<SyncWire.Column> = columnCache.getOrPut(table) {
        db().query("PRAGMA table_info(`$table`)").use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        SyncWire.Column(
                            name = c.getString(c.getColumnIndexOrThrow("name")),
                            type = c.getString(c.getColumnIndexOrThrow("type")).orEmpty(),
                            notNull = c.getInt(c.getColumnIndexOrThrow("notnull")) == 1,
                            default = c.getString(c.getColumnIndexOrThrow("dflt_value")),
                            pk = c.getInt(c.getColumnIndexOrThrow("pk")) > 0,
                        ),
                    )
                }
            }
        }
    }

    // State kept inside the database, so a restored backup rewinds it together with the data.

    fun cursor(garage: Long = OWN_GARAGE): Long? =
        if (garage == OWN_GARAGE) state("cursor")?.toLongOrNull()
        else db().query("SELECT `cursor` FROM sync_garages WHERE id = ?", arrayOf<Any>(garage)).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }

    fun setCursor(seq: Long, garage: Long = OWN_GARAGE) {
        if (garage == OWN_GARAGE) setState("cursor", seq.toString())
        else db().execSQL("UPDATE sync_garages SET `cursor` = ? WHERE id = ?", arrayOf<Any?>(seq, garage))
    }

    /** Set by "Delete all data"; consumed (returns true once) by the next sync. */
    fun consumeClearedFlag(): Boolean {
        val set = state("cleared") == "1"
        if (set) db().execSQL("DELETE FROM sync_state WHERE k = 'cleared'")
        return set
    }

    fun pendingCount(): Int = db().query("SELECT COUNT(*) FROM sync_outbox").use { it.moveToFirst(); it.getInt(0) }

    /** Unsent changes of one garage. */
    fun pendingCount(garage: Long): Int = queued().count { (tbl, uuid) -> garageOf(tbl, uuid) == garage }

    /** Live rows of a garage in the synced tables, except [excluded] (tables the server doesn't take yet). */
    fun liveRowCount(excluded: Set<String> = emptySet(), garage: Long = OWN_GARAGE): Int =
        SyncSchema.TABLES.filter { it.name !in excluded }.sumOf { t ->
            db().query("SELECT COUNT(*) FROM `${t.name}` WHERE ${SyncSchema.inGarage(t, garage)}").use { it.moveToFirst(); it.getInt(0) }
        }

    /** True when the phone's own garage has nothing at all (fresh install). */
    fun isEmpty(excluded: Set<String> = emptySet()): Boolean = liveRowCount(excluded) == 0

    private fun queued(): List<Pair<String, String>> = db().query("SELECT tbl, uuid FROM sync_outbox").use { c ->
        buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
    }

    /** The garage a row is in, null when this phone doesn't have it. */
    private fun rowGarage(tbl: String, uuid: String): Long? {
        if (tbl !in SyncSchema.TABLE_NAMES) return null
        val sql = when {
            tbl == "vehicles" -> "SELECT garageId FROM vehicles WHERE uuid = ?"
            SyncSchema.table(tbl).hasVehicle -> "SELECT v.garageId FROM `$tbl` r JOIN vehicles v ON v.id = r.vehicleId WHERE r.uuid = ?"
            else -> "SELECT $OWN_GARAGE FROM `$tbl` WHERE uuid = ?"
        }
        return db().query(sql, arrayOf(uuid)).use { if (it.moveToFirst()) it.getLong(0) else null }
    }

    /** The garage a row is in, or was in when it was deleted here. */
    private fun garageOf(tbl: String, uuid: String): Long = rowGarage(tbl, uuid)
        ?: db().query("SELECT garageId FROM sync_household_deletes WHERE tbl = ? AND uuid = ?", arrayOf(tbl, uuid)).use { if (it.moveToFirst()) it.getLong(0) else OWN_GARAGE }

    /** Drops tombstones that are sent, and the notes about them. */
    private fun forgetSentDeletes() {
        db().execSQL("DELETE FROM sync_tombstones WHERE NOT EXISTS (SELECT 1 FROM sync_outbox o WHERE o.tbl = sync_tombstones.tbl AND o.uuid = sync_tombstones.uuid)")
        db().execSQL("DELETE FROM sync_household_deletes WHERE NOT EXISTS (SELECT 1 FROM sync_tombstones t WHERE t.tbl = sync_household_deletes.tbl AND t.uuid = sync_household_deletes.uuid)")
    }

    // Push

    /**
     * Everything in the phone's own garage: rows plus tombstones (the first sync with a server). [excluded]
     * tables (ones the server doesn't support yet, see [GarageSyncRepository]) are left out.
     */
    fun collectAll(excluded: Set<String> = emptySet()): List<OutgoingRecord> = buildList {
        val vehicleUuids = vehicleUuidsById()
        for (t in SyncSchema.TABLES) {
            if (t.name in excluded) continue
            db().query("SELECT * FROM `${t.name}` WHERE ${SyncSchema.inGarage(t, OWN_GARAGE)}").use { c ->
                while (c.moveToNext()) add(outgoing(t.name, c, vehicleUuids, base = 0, outboxSeq = null))
            }
        }
        db().query("SELECT tbl, uuid, deletedAt FROM sync_tombstones").use { c ->
            while (c.moveToNext()) {
                if (c.getString(0) in excluded || garageOf(c.getString(0), c.getString(1)) != OWN_GARAGE) continue
                add(tombstone(c.getString(0), c.getString(1), c.getLong(2), 0, null))
            }
        }
    }.sortedBy { SyncWire.tableOrder(it.entity) }

    /** The rows of [garage] changed since the last push. [excluded] tables stay queued for a later server. */
    fun collectOutbox(excluded: Set<String> = emptySet(), garage: Long = OWN_GARAGE): List<OutgoingRecord> {
        val vehicleUuids = vehicleUuidsById()
        val entries = db().query("SELECT tbl, uuid, base, seq FROM sync_outbox ORDER BY seq").use { c ->
            buildList { while (c.moveToNext()) add(listOf(c.getString(0), c.getString(1), c.getLong(2), c.getLong(3))) }
        }
        return entries.mapNotNull { (tbl, uuid, base, seq) ->
            tbl as String; uuid as String; base as Long; seq as Long
            if (tbl !in SyncSchema.TABLE_NAMES || tbl in excluded || garageOf(tbl, uuid) != garage) return@mapNotNull null
            db().query("SELECT * FROM `$tbl` WHERE uuid = ?", arrayOf(uuid)).use { c ->
                if (c.moveToFirst()) return@mapNotNull outgoing(tbl, c, vehicleUuids, base, seq)
            }
            db().query("SELECT deletedAt FROM sync_tombstones WHERE tbl = ? AND uuid = ?", arrayOf(tbl, uuid)).use { c ->
                if (c.moveToFirst()) return@mapNotNull tombstone(tbl, uuid, c.getLong(0), base, seq)
            }
            // Changed and then removed in a way that left no tombstone: nothing to send.
            db().delete("sync_outbox", "tbl = ? AND uuid = ? AND seq <= ?", arrayOf<Any>(tbl, uuid, seq))
            null
        }.sortedBy { SyncWire.tableOrder(it.entity) }
    }

    fun outboxSignature(): OutboxSignature =
        db().query("SELECT COUNT(*), COALESCE(MAX(seq), 0) FROM sync_outbox").use { it.moveToFirst(); OutboxSignature(it.getInt(0), it.getLong(1)) }

    fun maxOutboxSeq(): Long = db().query("SELECT COALESCE(MAX(seq), 0) FROM sync_outbox").use { it.moveToFirst(); it.getLong(0) }

    /**
     * After a full first push of the phone's own garage: everything of it queued up to [seq] is on the
     * server now, except the [excluded] tables, which weren't sent. Those and the households' changes stay queued.
     */
    fun clearOutboxUpTo(seq: Long, excluded: Set<String> = emptySet()) {
        val sent = queued().filter { (tbl, uuid) -> tbl !in excluded && garageOf(tbl, uuid) == OWN_GARAGE }
        inTransaction {
            for ((tbl, uuid) in sent) db().delete("sync_outbox", "tbl = ? AND uuid = ? AND seq <= ?", arrayOf<Any>(tbl, uuid, seq))
            forgetSentDeletes()
        }
    }

    /** Clears pushed outbox entries unless the row changed again meanwhile (its seq moved on). */
    fun markPushed(records: List<OutgoingRecord>) {
        val d = db()
        inTransaction {
            for (r in records) {
                val seq = r.outboxSeq ?: continue
                d.delete("sync_outbox", "tbl = ? AND uuid = ? AND seq <= ?", arrayOf<Any>(r.entity, r.uuid, seq))
                if (r.deletedAt != null) d.delete("sync_tombstones", "tbl = ? AND uuid = ? AND NOT EXISTS (SELECT 1 FROM sync_outbox o WHERE o.tbl = ? AND o.uuid = ?)", arrayOf(r.entity, r.uuid, r.entity, r.uuid))
            }
            forgetSentDeletes()
        }
    }

    private fun outgoing(table: String, c: Cursor, vehicleUuids: Map<Long, String>, base: Long, outboxSeq: Long?): OutgoingRecord {
        val row = HashMap<String, Any?>()
        for (i in 0 until c.columnCount) {
            row[c.getColumnName(i)] = when (c.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> null
                Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                else -> c.getString(i)
            }
        }
        val vehicleUuid = (row["vehicleId"] as? Long)?.let { vehicleUuids[it] }
        return OutgoingRecord(
            entity = table,
            uuid = row["uuid"] as String,
            updatedAt = row["updatedAt"] as? Long ?: 0,
            deletedAt = null,
            base = base,
            fields = SyncWire.fields(row, vehicleUuid),
            outboxSeq = outboxSeq,
        )
    }

    private fun tombstone(tbl: String, uuid: String, deletedAt: Long, base: Long, seq: Long?) =
        OutgoingRecord(tbl, uuid, deletedAt, deletedAt, base, JsonObject(), seq)

    private fun vehicleUuidsById(): Map<Long, String> = db().query("SELECT id, uuid FROM vehicles").use { c ->
        buildMap { while (c.moveToNext()) put(c.getLong(0), c.getString(1)) }
    }

    // Apply

    /**
     * Outcome counters for the status line and logs. [orphanRecords] are the records whose vehicle
     * this phone doesn't have (yet); [pull] retries them.
     */
    data class ApplyResult(
        val applied: Int,
        val skippedPending: Int,
        val orphans: Int,
        val files: Set<String>,
        val orphanRecords: List<RemoteRecord> = emptyList(),
        /** Records left alone because this phone has them in another garage. */
        val otherGarage: Int = 0,
    )

    /**
     * Writes server records with the triggers off. Rows with an unpushed local change are skipped
     * unless [force] (the server already decided against them: a "stale" push result).
     *
     * @param sentSeqs with [force]: the outbox seq each record had when it was pushed. A row the
     *   user changed again since then (its outbox seq moved on) is skipped, so the newer edit stays
     *   queued instead of being overwritten by the server's answer to the older one.
     * @param newCursor saved in the same transaction, but only when no record was an orphan: the
     *   cursor must never move past a record that wasn't written.
     * @param garage where the records come from. New vehicles are put in it; a record this phone
     *   already has in another garage is skipped (the same car can be in both on the server when a
     *   phone was once paired with each), and read again once the other garage leaves the phone.
     */
    fun apply(
        records: List<RemoteRecord>,
        force: Boolean,
        newCursor: Long? = null,
        sentSeqs: Map<Pair<String, String>, Long>? = null,
        garage: Long = OWN_GARAGE,
    ): ApplyResult {
        val d = db()
        var applied = 0
        var skipped = 0
        var otherGarage = 0
        val orphans = ArrayList<RemoteRecord>()
        val files = HashSet<String>()
        val deletedVehicles = records.filter { it.entity == "vehicles" && it.deletedAt != null }.mapTo(HashSet()) { it.uuid }
        inTransaction {
            setState("applying", "1")
            for (r in applyOrder(records)) {
                if (r.entity !in SyncSchema.TABLE_NAMES) continue // unknown to this app version
                if (garage != OWN_GARAGE && r.entity in OWN_ONLY) continue
                if (rowGarage(r.entity, r.uuid).let { it != null && it != garage }) { otherGarage++; continue }
                val queuedSeq = d.query("SELECT seq FROM sync_outbox WHERE tbl = ? AND uuid = ?", arrayOf(r.entity, r.uuid)).use { if (it.moveToFirst()) it.getLong(0) else null }
                val changedSincePush = queuedSeq != null && sentSeqs != null && queuedSeq > (sentSeqs[r.entity to r.uuid] ?: Long.MIN_VALUE)
                if (queuedSeq != null && (!force || changedSincePush)) {
                    if (r.deletedAt == null && deletedVehicles.isNotEmpty()) followVehicle(d, r, deletedVehicles)
                    skipped++
                    continue
                }
                if (r.deletedAt != null) {
                    d.delete(r.entity, "uuid = ?", arrayOf(r.uuid))
                } else {
                    when (upsert(d, r, garage)) {
                        Upsert.ORPHAN -> { orphans += r; continue }
                        Upsert.OTHER_GARAGE -> { otherGarage++; continue }
                        Upsert.OK -> files += SyncWire.referencedFiles(r.fields)
                    }
                    d.delete("sync_tombstones", "tbl = ? AND uuid = ?", arrayOf(r.entity, r.uuid))
                }
                if (force) d.delete("sync_outbox", "tbl = ? AND uuid = ?", arrayOf(r.entity, r.uuid))
                applied++
            }
            if (otherGarage > 0) setState(skippedKey(garage), "1")
            if (newCursor != null && orphans.isEmpty()) setCursor(newCursor, garage)
            d.delete("sync_state", "k = 'applying'", null)
        }
        return ApplyResult(applied, skipped, orphans.size, files, orphans, otherGarage)
    }

    /** [pull] of the phone's own garage. */
    fun pull(fetch: (since: Long) -> ChangesPage): ApplyResult = pull(OWN_GARAGE, fetch)

    /**
     * Pulls every change after the saved cursor, page by page ([fetch] is `GET /changes?since=`).
     *
     * The server lists each record once, at the sequence number of its latest change, so a record
     * can come pages before its vehicle (the vehicle was edited later). Such orphans are kept and
     * retried with every following page, and the cursor stays before them until they are written;
     * an interrupted pull then starts over from there instead of skipping them for good. Records
     * still without a vehicle after the last page belong to a vehicle that is deleted, and are
     * dropped as before.
     */
    fun pull(garage: Long, fetch: (since: Long) -> ChangesPage): ApplyResult {
        var cursor = cursor(garage) ?: 0
        val parked = LinkedHashMap<Pair<String, String>, RemoteRecord>()
        var applied = 0
        var skipped = 0
        var otherGarage = 0
        val files = HashSet<String>()
        while (true) {
            val page = fetch(cursor)
            // A newer version of a parked record supersedes it.
            for (r in page.records) parked.remove(r.entity to r.uuid)
            val r = apply(parked.values.toList() + page.records, force = false, newCursor = page.next, garage = garage)
            parked.clear()
            for (o in r.orphanRecords) parked[o.entity to o.uuid] = o
            applied += r.applied
            skipped += r.skippedPending
            otherGarage += r.otherGarage
            files += r.files
            cursor = page.next
            if (!page.more) break
        }
        setCursor(cursor, garage)
        return ApplyResult(applied, skipped, parked.size, files, parked.values.toList(), otherGarage)
    }

    /**
     * Every file name the synced rows of [garage] point to (photos, scans, PDFs, service attachments), except
     * in [excluded] tables. The sync downloads the ones missing on this phone, so a download that
     * failed (or a cycle interrupted before its downloads) is retried instead of lost.
     */
    fun referencedFiles(excluded: Set<String> = emptySet(), garage: Long = OWN_GARAGE): Set<String> = buildSet {
        for (t in SyncSchema.TABLES) {
            if (t.name in excluded) continue
            val fileColumns = columns(t.name).map { it.name }.filter { SyncWire.isFileColumn(it) || it == SyncWire.ATTACHMENTS }
            if (fileColumns.isEmpty()) continue
            db().query("SELECT ${fileColumns.joinToString { "`$it`" }} FROM `${t.name}` WHERE ${SyncSchema.inGarage(t, garage)}").use { c ->
                while (c.moveToNext()) {
                    val fields = JsonObject()
                    for (i in fileColumns.indices) if (!c.isNull(i)) fields.addProperty(fileColumns[i], c.getString(i))
                    addAll(SyncWire.referencedFiles(fields))
                }
            }
        }
    }

    private enum class Upsert { OK, ORPHAN, OTHER_GARAGE }

    /**
     * Writes first (parents first), then deletes (children first). A vehicle's tombstone thus comes
     * after its records' newer versions: when duplicate vehicles are merged in the browser, the
     * records are moved to the kept vehicle before the copy (and its FK cascade) goes.
     */
    private fun applyOrder(records: List<RemoteRecord>): List<RemoteRecord> {
        val (deletes, writes) = records.partition { it.deletedAt != null }
        return writes.sortedBy { SyncWire.tableOrder(it.entity) } + deletes.sortedByDescending { SyncWire.tableOrder(it.entity) }
    }

    /**
     * A row with a queued local edit keeps its fields, but when its vehicle is one of the
     * [deletedVehicles] of this batch and the server moved the record to another vehicle this phone
     * has (duplicate vehicles merged in the browser), it follows; otherwise deleting the duplicate
     * would cascade into the row and lose it along with the local edit. The queued edit is pushed
     * with the new vehicle next. A row the user moved locally isn't touched (its vehicle stays).
     */
    private fun followVehicle(d: SupportSQLiteDatabase, r: RemoteRecord, deletedVehicles: Set<String>) {
        if (SyncSchema.table(r.entity).key != SyncSchema.Key.Random || columns(r.entity).none { it.name == "vehicleId" }) return
        val vUuid = r.fields.get("vehicleUuid")?.takeIf { it.isJsonPrimitive }?.asString ?: return
        val vehicleId = d.query("SELECT id FROM vehicles WHERE uuid = ?", arrayOf(vUuid)).use { if (it.moveToFirst()) it.getLong(0) else null } ?: return
        val marks = deletedVehicles.joinToString { "?" }
        d.execSQL(
            "UPDATE `${r.entity}` SET vehicleId = ? WHERE uuid = ? AND vehicleId IN (SELECT id FROM vehicles WHERE uuid IN ($marks))",
            (listOf<Any?>(vehicleId, r.uuid) + deletedVehicles).toTypedArray(),
        )
    }

    private fun upsert(d: SupportSQLiteDatabase, r: RemoteRecord, garage: Long): Upsert {
        val cols = columns(r.entity)
        val hasVehicle = cols.any { it.name == "vehicleId" }
        var vehicleId: Long? = null
        if (hasVehicle) {
            val vUuid = r.fields.get("vehicleUuid")?.takeIf { it.isJsonPrimitive }?.asString ?: return Upsert.ORPHAN
            vehicleId = d.query("SELECT id FROM vehicles WHERE uuid = ?", arrayOf(vUuid)).use { if (it.moveToFirst()) it.getLong(0) else null }
                ?: return Upsert.ORPHAN
            if (rowGarage("vehicles", vUuid) != garage) return Upsert.OTHER_GARAGE
        }
        val exists = d.query("SELECT 1 FROM `${r.entity}` WHERE uuid = ?", arrayOf(r.uuid)).use { it.moveToFirst() }
        val values = SyncWire.columnValues(r.fields, cols, forInsert = !exists).toMutableMap()
        values["updatedAt"] = r.updatedAt
        if (exists) {
            if (hasVehicle) values["vehicleId"] = vehicleId
            val sets = values.keys.joinToString { "`$it` = ?" }
            d.execSQL("UPDATE `${r.entity}` SET $sets WHERE uuid = ?", (values.values + r.uuid).toTypedArray())
        } else {
            values["uuid"] = r.uuid
            if (r.entity == "vehicles") values["garageId"] = garage
            if (hasVehicle) values["vehicleId"] = vehicleId
            // 1:1 / natural-key tables: a local row for the same key under an older uuid is replaced.
            val names = values.keys.joinToString { "`$it`" }
            d.execSQL("INSERT OR REPLACE INTO `${r.entity}` ($names) VALUES (${values.keys.joinToString { "?" }})", values.values.toTypedArray())
        }
        return Upsert.OK
    }

    private fun state(k: String): String? = db().query("SELECT v FROM sync_state WHERE k = ?", arrayOf(k)).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun setState(k: String, v: String) = db().execSQL("INSERT OR REPLACE INTO sync_state (k, v) VALUES (?, ?)", arrayOf(k, v))

    /** Forgets the server cursor, so the next sync is a first sync again (e.g. a different server). */
    fun reset() {
        db().execSQL("DELETE FROM sync_state WHERE k IN ('cursor', '$OWN_GARAGE_ID', '$OWN_GARAGE_CHANGED')")
    }

    /**
     * Remembers which garage on the server is this phone's own. When it isn't the one from last time (connected
     * again as someone else, or with an app password for another garage), the cursor and the unsent changes
     * belong to the old one: the next sync is a first sync, which asks before it combines anything.
     */
    fun noteOwnGarage(serverId: Long?) {
        if (serverId == null) return
        val before = state(OWN_GARAGE_ID)?.toLongOrNull()
        if (before == serverId) return
        if (before != null) {
            reset()
            setState(OWN_GARAGE_CHANGED, "1")
        }
        setState(OWN_GARAGE_ID, serverId.toString())
    }

    /** True from the moment the phone's own garage changed until its first sync is done: its data belongs to the old one. */
    fun ownGarageChanged(): Boolean = state(OWN_GARAGE_CHANGED) != null

    fun forgetOwnGarageChange() = db().execSQL("DELETE FROM sync_state WHERE k = '$OWN_GARAGE_CHANGED'")

    // First sync with a server that already has data (SyncMerge)

    /**
     * "Replace this phone's data with the server's": removes every synced row of one garage with the
     * triggers off (no tombstones, nothing to push) and forgets its cursor, so the next pull loads that
     * garage from the start. Other garages and device-local tables (LubeLogger delete queue) stay.
     */
    fun wipeForReplace(garage: Long = OWN_GARAGE) {
        val d = db()
        inTransaction {
            val queued = queued().filter { (tbl, uuid) -> garageOf(tbl, uuid) == garage }
            setState("applying", "1")
            for ((tbl, uuid) in queued) {
                d.delete("sync_outbox", "tbl = ? AND uuid = ?", arrayOf<Any>(tbl, uuid))
                d.delete("sync_tombstones", "tbl = ? AND uuid = ?", arrayOf<Any>(tbl, uuid))
            }
            for (t in SyncSchema.TABLES.asReversed()) d.execSQL("DELETE FROM `${t.name}` WHERE ${SyncSchema.inGarage(t, garage)}")
            forgetSentDeletes()
            if (garage == OWN_GARAGE) d.execSQL("DELETE FROM sync_state WHERE k = 'cursor'")
            else d.execSQL("UPDATE sync_garages SET `cursor` = NULL WHERE id = ?", arrayOf<Any?>(garage))
            rereadSkipped()
            d.delete("sync_state", "k = 'applying'", null)
        }
    }

    // Household garages (Vectura-Garage-Server#105)

    private fun skippedKey(garage: Long) = "skipped_other_garage_$garage"

    /** A garage left the phone: the others that skipped records because of it are read from the start again. */
    private fun rereadSkipped() {
        val prefix = skippedKey(OWN_GARAGE).removeSuffix(OWN_GARAGE.toString())
        val garages = db().query("SELECT k FROM sync_state WHERE k LIKE ?", arrayOf("$prefix%")).use { c ->
            buildList { while (c.moveToNext()) c.getString(0).removePrefix(prefix).toLongOrNull()?.let(::add) }
        }
        for (g in garages) {
            if (cursor(g) != null) setCursor(0, g)
            db().execSQL("DELETE FROM sync_state WHERE k = ?", arrayOf<Any?>(skippedKey(g)))
        }
    }

    /** The households known to this phone, by name. */
    fun households(): List<SyncGarage> =
        db().query("SELECT id, name, role, currency, enabled, `cursor`, lastError FROM sync_garages ORDER BY name COLLATE NOCASE, id").use { c ->
            buildList {
                while (c.moveToNext()) add(
                    SyncGarage(
                        c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getInt(4) == 1,
                        if (c.isNull(5)) null else c.getLong(5), if (c.isNull(6)) null else c.getString(6),
                    ),
                )
            }
        }

    /** Adds a household (switched off) or takes over its new name, role and currency. */
    fun saveHousehold(g: RemoteGarage) = inTransaction {
        db().execSQL("UPDATE sync_garages SET name = ?, role = ?, currency = ? WHERE id = ?", arrayOf<Any?>(g.name, g.role, g.currency, g.id))
        db().execSQL(
            "INSERT INTO sync_garages (id, name, role, currency, enabled) SELECT ?, ?, ?, ?, 0 WHERE NOT EXISTS (SELECT 1 FROM sync_garages WHERE id = ?)",
            arrayOf<Any?>(g.id, g.name, g.role, g.currency, g.id),
        )
    }

    fun setHouseholdEnabled(garage: Long, enabled: Boolean) = inTransaction {
        db().execSQL("UPDATE sync_garages SET enabled = ?, lastError = NULL WHERE id = ?", arrayOf<Any?>(if (enabled) 1 else 0, garage))
    }

    fun setHouseholdError(garage: Long, error: String?) = inTransaction {
        db().execSQL("UPDATE sync_garages SET lastError = ? WHERE id = ?", arrayOf<Any?>(error, garage))
    }

    /** Forgets a household and removes its vehicles from this phone; nothing is deleted on the server. */
    fun removeHousehold(garage: Long) {
        require(garage != OWN_GARAGE)
        wipeForReplace(garage)
        inTransaction {
            db().execSQL("DELETE FROM sync_garages WHERE id = ?", arrayOf<Any?>(garage))
            db().execSQL("DELETE FROM sync_state WHERE k = ?", arrayOf<Any?>(skippedKey(garage)))
        }
    }

    fun vehicleCount(garage: Long): Int =
        db().query("SELECT COUNT(*) FROM vehicles WHERE garageId = ?", arrayOf<Any>(garage)).use { it.moveToFirst(); it.getInt(0) }

    /**
     * Gives matched local rows the server's keys ([MergePlan.renames]) with the triggers off.
     * Children keep pointing at their vehicle by local id, so only the `uuid` column changes.
     */
    fun rekey(renames: Map<Pair<String, String>, String>) {
        if (renames.isEmpty()) return
        val d = db()
        inTransaction {
            setState("applying", "1")
            for ((key, newUuid) in renames) {
                val (tbl, oldUuid) = key
                if (tbl !in SyncSchema.TABLE_NAMES || rowGarage(tbl, newUuid).let { it != null && it != OWN_GARAGE }) continue
                d.execSQL("UPDATE `$tbl` SET uuid = ? WHERE uuid = ?", arrayOf(newUuid, oldUuid))
                d.delete("sync_tombstones", "tbl = ? AND uuid = ?", arrayOf(tbl, oldUuid))
            }
            d.delete("sync_state", "k = 'applying'", null)
        }
    }

    companion object {
        /** This phone's own garage: the one its app password is bound to. */
        const val OWN_GARAGE = 0L

        /** `sync_state` key of [noteOwnGarage]. */
        private const val OWN_GARAGE_ID = "own_garage_id"

        /** `sync_state` key of [ownGarageChanged]. */
        private const val OWN_GARAGE_CHANGED = "own_garage_changed"

        /** Tables without a vehicle: a household's custom task names aren't mixed into the phone's own. */
        private val OWN_ONLY = SyncSchema.TABLES.filter { it.name != "vehicles" && !it.hasVehicle }.map { it.name }.toSet()
    }
}
