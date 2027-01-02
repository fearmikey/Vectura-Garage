package com.fearmikey.garage.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import com.fearmikey.garage.data.local.entity.SyncGarage
import kotlinx.coroutines.flow.Flow

/** Read side of `sync_garages`; the sync engine writes it. */
@Dao
interface SyncGarageDao {
    @Query("SELECT * FROM sync_garages ORDER BY name COLLATE NOCASE, id")
    fun observeAll(): Flow<List<SyncGarage>>
}
