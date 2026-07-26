package com.hayesbh.averyscoloringbook.data.progress

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "drawing_progress")
data class DrawingProgressEntity(
    @PrimaryKey val drawingId: String,
    val contentVersion: Int,
    val updatedAtEpochMs: Long,
    val lastOpenedAtEpochMs: Long,
    val touchedRegionCount: Int,
    val totalProgressRegionCount: Int,
    val actionCount: Long,
    val checkpointRevision: Long,
    val previewRelativePath: String?,
    val state: String,
    val needsRepair: Boolean,
)

@Dao
interface DrawingProgressDao {
    @Query("SELECT * FROM drawing_progress")
    fun observeAll(): Flow<List<DrawingProgressEntity>>

    @Query("SELECT * FROM drawing_progress")
    fun getAllForBackup(): List<DrawingProgressEntity>

    @Query("SELECT * FROM drawing_progress WHERE drawingId = :drawingId")
    fun getByDrawingId(drawingId: String): DrawingProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsert(progress: DrawingProgressEntity)
}

@Database(
    entities = [DrawingProgressEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class DrawingProgressDatabase : RoomDatabase() {
    abstract fun progressDao(): DrawingProgressDao

    companion object {
        @Volatile
        private var instance: DrawingProgressDatabase? = null

        fun from(context: Context): DrawingProgressDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    DrawingProgressDatabase::class.java,
                    "drawing-progress.db",
                ).build().also { instance = it }
            }
    }
}
