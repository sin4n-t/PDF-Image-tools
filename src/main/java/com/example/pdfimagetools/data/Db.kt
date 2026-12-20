package com.example.pdfimagetools.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "history")
data class HistoryItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val path: String,
    val mime: String,
    val size: Long,
    val time: Long,
    val tool: String
)

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY time DESC") fun all(): Flow<List<HistoryItem>>
    @Query("SELECT * FROM history") suspend fun list(): List<HistoryItem>
    @Insert suspend fun insert(items: List<HistoryItem>)
    @Query("DELETE FROM history WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM history") suspend fun clear()
    @Query("UPDATE history SET name = :name, path = :path WHERE id = :id") suspend fun rename(id: Long, name: String, path: String)
    @Query("UPDATE history SET name = :name, path = :path WHERE path = :old") suspend fun renameByPath(old: String, name: String, path: String)
}

@Database(entities = [HistoryItem::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun history(): HistoryDao
}
