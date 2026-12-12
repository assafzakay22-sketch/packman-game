package com.example.screenshotorganizer.data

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

@Entity(tableName = "screenshots")
data class Screenshot(
    @PrimaryKey val uri: String,
    val category: String,
    val tags: String,
    val text: String,
    val date: Long,
    val hash: String,
    val path: String
)

@Dao
interface ScreenshotDao {
    @Query("SELECT * FROM screenshots ORDER BY date DESC")
    fun observeAll(): Flow<List<Screenshot>>

    @Query("SELECT * FROM screenshots ORDER BY date DESC")
    suspend fun all(): List<Screenshot>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(item: Screenshot)

    @Query("DELETE FROM screenshots WHERE uri = :uri")
    suspend fun delete(uri: String)
}

@Database(entities = [Screenshot::class], version = 1, exportSchema = false)
abstract class ScreenshotDatabase : RoomDatabase() {
    abstract fun screenshots(): ScreenshotDao

    companion object {
        @Volatile private var instance: ScreenshotDatabase? = null
        fun get(context: Context): ScreenshotDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, ScreenshotDatabase::class.java, "screenshots.db")
                .build().also { instance = it }
        }
    }
}
