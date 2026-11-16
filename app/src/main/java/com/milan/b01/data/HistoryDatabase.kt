package com.milan.b01.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

/** 车况采样点：充电曲线与里程统计都从这里重建。 */
@Entity(tableName = "status_samples")
data class StatusSample(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val vin: String,
    val atMs: Long,
    val soc: Double,
    val charging: Boolean,
    val rangeKm: Double?,
    val odometerKm: Double?,
)

@Dao
interface StatusSampleDao {

    @Insert
    suspend fun insert(sample: StatusSample)

    @Query("SELECT * FROM status_samples WHERE vin = :vin ORDER BY atMs DESC LIMIT 1")
    suspend fun latest(vin: String): StatusSample?

    @Query("SELECT * FROM status_samples WHERE vin = :vin AND atMs >= :sinceMs ORDER BY atMs ASC")
    suspend fun since(vin: String, sinceMs: Long): List<StatusSample>

    @Query("DELETE FROM status_samples WHERE atMs < :beforeMs")
    suspend fun deleteOlderThan(beforeMs: Long)

    @Query("DELETE FROM status_samples")
    suspend fun clear()
}

@Database(entities = [StatusSample::class], version = 1, exportSchema = false)
abstract class MilanDatabase : RoomDatabase() {

    abstract fun samples(): StatusSampleDao

    companion object {
        @Volatile
        private var instance: MilanDatabase? = null

        fun get(context: Context): MilanDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MilanDatabase::class.java,
                    "milan_history.db",
                ).build().also { instance = it }
            }
    }
}
