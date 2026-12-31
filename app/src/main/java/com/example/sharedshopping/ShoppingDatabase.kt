package com.example.sharedshopping

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "lists")
data class ListRow(@PrimaryKey val id: String, val name: String, val shared: Boolean = false)

@Entity(tableName = "items", indices = [Index("listId")])
data class ItemRow(
    @PrimaryKey val id: String,
    val listId: String,
    val name: String,
    val quantity: String = "",
    val note: String = "",
    val checked: Boolean = false,
    val position: Int = 1000
)

@Entity(tableName = "outbox", indices = [Index(value = ["id"], unique = true)])
data class OutboxRow(@PrimaryKey(autoGenerate = true) val seq: Long = 0, val id: String, val json: String)

@Entity(tableName = "session")
data class SessionRow(
    @PrimaryKey val slot: Int = 1,
    val endpoint: String,
    val householdId: String,
    val deviceId: String,
    val role: String,
    val encryptedToken: String,
    val cursor: Long = 0
)

@Entity(tableName = "projection_chunks")
data class ProjectionChunk(@PrimaryKey val part: Int, val data: String)

@Entity(tableName = "metadata")
data class MetaRow(@PrimaryKey val key: String, val value: String)

@Entity(tableName = "suggestions")
data class SuggestionRow(@PrimaryKey val key: String, val name: String, val lastUsed: Long)

@Dao
interface ShoppingDao {
    @Query("SELECT * FROM lists ORDER BY name COLLATE NOCASE, id")
    fun lists(): Flow<List<ListRow>>

    @Query("SELECT * FROM items ORDER BY position, id")
    fun items(): Flow<List<ItemRow>>

    @Query("SELECT * FROM suggestions ORDER BY lastUsed DESC LIMIT 200")
    fun suggestions(): Flow<List<SuggestionRow>>

    @Query("SELECT * FROM session WHERE slot=1")
    fun sessionFlow(): Flow<SessionRow?>

    @Query("SELECT COUNT(*) FROM outbox")
    fun pending(): Flow<Int>

    @Query("SELECT * FROM session WHERE slot=1")
    suspend fun session(): SessionRow?

    @Query("SELECT * FROM lists ORDER BY id")
    suspend fun allLists(): List<ListRow>

    @Query("SELECT * FROM items WHERE listId=:id ORDER BY position,id")
    suspend fun listItems(id: String): List<ItemRow>

    @Query("SELECT * FROM lists WHERE id=:id")
    suspend fun list(id: String): ListRow?

    @Query("SELECT * FROM items WHERE id=:id")
    suspend fun item(id: String): ItemRow?

    @Query("SELECT items.id FROM items JOIN lists ON items.listId=lists.id WHERE lists.shared=0")
    suspend fun localItemIds(): List<String>

    @Query("SELECT * FROM outbox ORDER BY seq LIMIT :limit")
    suspend fun outbox(limit: Int): List<OutboxRow>

    @Query("SELECT * FROM outbox ORDER BY seq")
    suspend fun allOutbox(): List<OutboxRow>

    @Query("SELECT * FROM projection_chunks ORDER BY part")
    suspend fun projection(): List<ProjectionChunk>

    @Insert suspend fun putChunks(rows: List<ProjectionChunk>)

    @Query("DELETE FROM projection_chunks")
    suspend fun clearProjection()

    @Query("SELECT * FROM metadata WHERE key=:key")
    suspend fun meta(key: String): MetaRow?

    @Query("DELETE FROM metadata WHERE key=:key")
    suspend fun removeMeta(key: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putList(row: ListRow)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putItem(row: ItemRow)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSession(row: SessionRow)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putMeta(row: MetaRow)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putSuggestion(row: SuggestionRow)

    @Insert suspend fun enqueue(row: OutboxRow)

    @Query("DELETE FROM items WHERE id=:id")
    suspend fun removeItem(id: String)

    @Query("DELETE FROM items WHERE listId=:id")
    suspend fun removeItems(id: String)

    @Query("DELETE FROM lists WHERE id=:id")
    suspend fun removeList(id: String)

    @Query("DELETE FROM outbox WHERE id IN (:ids)")
    suspend fun ack(ids: List<String>)

    @Query("DELETE FROM outbox")
    suspend fun clearOutbox()

    @Query("DELETE FROM session")
    suspend fun clearSession()

    @Query("DELETE FROM suggestions WHERE key NOT IN (SELECT key FROM suggestions ORDER BY lastUsed DESC LIMIT 200)")
    suspend fun pruneSuggestions()
}

@Database(
    entities = [
        ListRow::class, ItemRow::class, OutboxRow::class, SessionRow::class,
        ProjectionChunk::class, MetaRow::class, SuggestionRow::class
    ],
    version = 1,
    exportSchema = true
)
abstract class ShoppingDatabase : RoomDatabase() {
    abstract fun dao(): ShoppingDao
}
