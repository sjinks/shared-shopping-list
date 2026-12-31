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
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

internal fun uid(): String = UUID.randomUUID().toString()
internal fun validText(s: String, max: Int): Boolean {
    if (s.length > max) return false
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c.code in 0..8 || c.code in 11..12 || c.code in 14..31 || c.code == 127) return false
        if (Character.isHighSurrogate(c)) {
            if (i + 1 >= s.length || !Character.isLowSurrogate(s[i + 1])) return false
            i++
        } else if (Character.isLowSurrogate(c)) {
            return false
        }
        i++
    }
    return true
}
internal fun validName(s: String) = s.trim().isNotEmpty() && validText(s.trim(), 120)
internal fun validDeviceName(s: String) = s.trim().isNotEmpty() && validText(s.trim(), 80)
internal fun positionAfter(last: Int?): Int = ((last ?: 0).toLong() + 1000).coerceAtMost(1_000_000_000).toInt()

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

/** Small server-authoritative materialized projection; tombstones are retained to prevent resurrection. */
internal class Projection(
    val lists: MutableMap<String, ListRow> = linkedMapOf(),
    val items: MutableMap<String, ItemRow> = linkedMapOf(),
    val deletedLists: MutableSet<String> = linkedSetOf(),
    val deletedItems: MutableSet<String> = linkedSetOf()
) {
    fun apply(op: JSONObject) {
        val list = op.getString("listId")
        when (op.getString("type")) {
            "list.create" -> if (list !in deletedLists && list !in lists) {
                lists[list] = ListRow(list, op.getString("name"), true)
            }

            "list.patch" -> lists[list]?.let { old ->
                val patch = op.getJSONObject("patch")
                if (patch.has("name")) lists[list] = old.copy(name = patch.getString("name"))
            }

            "list.delete" -> {
                lists.remove(list)
                deletedLists.add(list)
                items.values.filter { it.listId == list }.forEach {
                    deletedItems.add(it.id)
                    items.remove(it.id)
                }
            }

            "item.create" -> {
                val id = op.getString("itemId")
                if (list in lists && id !in deletedItems && id !in items) {
                    items[id] =
                        ItemRow(
                            id,
                            list,
                            op.getString("name"),
                            op.getString("quantity"),
                            op.getString("note"),
                            op.getBoolean("checked"),
                            op.getInt("position")
                        )
                }
            }

            "item.patch" -> {
                val id = op.getString("itemId")
                items[id]?.takeIf { it.listId == list }?.let { old ->
                    val p = op.getJSONObject("patch")
                    items[id] =
                        old.copy(
                            name = p.optString("name", old.name),
                            quantity = p.optString("quantity", old.quantity),
                            note = p.optString("note", old.note),
                            checked = p.optBoolean("checked", old.checked),
                            position = p.optInt("position", old.position)
                        )
                }
            }

            "item.delete" -> {
                val id = op.getString("itemId")
                if (items[id]?.listId == list) items.remove(id)
                if (list in lists) deletedItems.add(id)
            }

            else -> error("Unknown operation")
        }
    }
    fun encode(): String = JSONObject()
        .put("lists", JSONArray(lists.values.map { JSONObject().put("id", it.id).put("name", it.name) }))
        .put(
            "items",
            JSONArray(
                items.values.map {
                    JSONObject().put("id", it.id).put("listId", it.listId).put("name", it.name)
                        .put(
                            "quantity",
                            it.quantity
                        ).put("note", it.note).put("checked", it.checked).put("position", it.position)
                }
            )
        )
        .put(
            "deletedLists",
            JSONArray(deletedLists.toList())
        ).put("deletedItems", JSONArray(deletedItems.toList())).toString()
    companion object {
        fun decode(raw: String): Projection {
            val json = JSONObject(raw)
            val p = Projection()
            fun each(key: String, f: (JSONObject) -> Unit) {
                json.optJSONArray(key)?.let { a -> for (i in 0 until a.length()) f(a.getJSONObject(i)) }
            }
            each("lists") { p.lists[it.getString("id")] = ListRow(it.getString("id"), it.getString("name"), true) }
            each("items") { j ->
                p.items[j.getString("id")] =
                    ItemRow(
                        j.getString("id"),
                        j.getString("listId"),
                        j.getString("name"),
                        j.getString("quantity"),
                        j.getString("note"),
                        j.getBoolean("checked"),
                        j.getInt("position")
                    )
            }
            json.optJSONArray("deletedLists")?.let { a ->
                for (i in 0 until a.length()) p.deletedLists.add(a.getString(i))
            }
            json.optJSONArray("deletedItems")?.let { a ->
                for (i in 0 until a.length()) p.deletedItems.add(a.getString(i))
            }
            return p
        }
    }
}
internal fun mutation(type: String, listId: String, itemId: String? = null): JSONObject =
    JSONObject().put("id", uid()).put("type", type).put("listId", listId).also {
        if (itemId != null) it.put("itemId", itemId)
    }
internal fun createList(row: ListRow): JSONObject = mutation("list.create", row.id).put("name", row.name)
internal fun createItem(row: ItemRow): JSONObject = mutation("item.create", row.listId, row.id).put("name", row.name)
    .put("quantity", row.quantity).put("note", row.note).put("checked", row.checked).put("position", row.position)

/** Plain list compatibility: use the same bounded parser and never infer a title. */
internal fun parseSharedText(raw: String): List<String> =
    parseImportRows(raw, skipHeading = false, formatted = false).map { it.name }
