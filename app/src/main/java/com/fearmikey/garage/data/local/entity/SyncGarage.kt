package com.fearmikey.garage.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A household garage on Vectura Garage Server that this account is in (Vectura-Garage-Server#105, schema v55).
 * The phone's own garage has no row here: its vehicles have [Vehicle.garageId] 0 and its cursor stays in
 * `sync_state`, so phones with one garage keep working as before.
 *
 * Device-local, never synced. Backups keep the row without its cursor and leave its vehicles out.
 */
@Entity(tableName = "sync_garages")
data class SyncGarage(
    /** The garage's id on the server, always above 0. */
    @PrimaryKey
    val id: Long,
    val name: String,
    /** owner, editor or viewer; anything else counts as viewer. */
    val role: String,
    /** The currency its amounts are in (ISO code); the app doesn't convert them. */
    @ColumnInfo(defaultValue = "")
    val currency: String = "",
    /** Shown on this phone. Off until the user turns it on. */
    @ColumnInfo(defaultValue = "0")
    val enabled: Boolean = false,
    /** The server's sequence number up to which this garage was pulled; null before its first full pull. */
    val cursor: Long? = null,
    /** Why this garage's last sync failed, or null. */
    val lastError: String? = null,
) {
    val canEdit: Boolean get() = canEdit(role)

    companion object {
        fun canEdit(role: String): Boolean = role == "owner" || role == "editor"
    }
}
