package com.example.sharedshopping

import android.content.Context
import android.util.Base64
import androidx.room.Room
import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

internal data class DeviceMember(val id: String, val name: String, val role: String)
internal data class SyncResult(val ignored: Int = 0)

private const val SYNC_BATCH_SIZE = 30
private const val MAX_SYNC_PAGES = 500
private const val PROJECTION_CHUNK_SIZE = 64 * 1024

private data class SyncUpdate(val cursor: Long, val acks: Set<String>, val ignored: Int)

internal class ShoppingRepository(
    private val db: ShoppingDatabase,
    private val vault: TokenStore = KeyVault(),
    private val transport: SyncTransport = HttpTransport()
) {
    private val dao = db.dao()
    private val network = Mutex()
    val lists = dao.lists()
    val items = dao.items()
    val suggestions = dao.suggestions()
    val session = dao.sessionFlow()
    val pending = dao.pending()
    suspend fun seed(name: String) = db.withTransaction {
        if (dao.meta("initialized") == null) {
            dao.putList(ListRow(uid(), name))
            dao.putMeta(MetaRow("initialized", "yes"))
        }
    }
    private suspend fun queue(op: JSONObject) {
        dao.enqueue(OutboxRow(id = op.getString("id"), json = op.toString()))
    }
    suspend fun newList(name: String): String = db.withTransaction {
        require(validName(name))
        val id = uid()
        dao.putList(ListRow(id, name.trim()))
        id
    }
    suspend fun renameList(id: String, name: String) = db.withTransaction {
        require(validName(name))
        val list = dao.list(id) ?: return@withTransaction
        dao.putList(list.copy(name = name.trim()))
        if (list.shared) queue(mutation("list.patch", id).put("patch", JSONObject().put("name", name.trim())))
    }
    suspend fun deleteList(id: String) = db.withTransaction {
        val list = dao.list(id) ?: return@withTransaction
        dao.removeItems(id)
        dao.removeList(id)
        if (list.shared) queue(mutation("list.delete", id))
    }
    suspend fun addItem(listId: String, name: String, quantity: String = "", note: String = ""): String =
        db.withTransaction {
            require(validName(name) && validText(quantity, MAX_QUANTITY_LENGTH) && validText(note, MAX_NOTE_LENGTH))
            val list = requireNotNull(dao.list(listId))
            val row =
                ItemRow(
                    uid(),
                    listId,
                    name.trim(),
                    quantity.trim(),
                    note.trim(),
                    position = positionAfter(dao.listItems(listId).lastOrNull()?.position)
                )
            dao.putItem(row)
            dao.putSuggestion(
                SuggestionRow(row.name.lowercase(java.util.Locale.ROOT), row.name, System.currentTimeMillis())
            )
            dao.pruneSuggestions()
            if (list.shared) queue(createItem(row))
            row.id
        }
    suspend fun importItems(listId: String, lines: List<ImportRow>, expectedShared: Boolean? = null) =
        db.withTransaction {
            require(lines.size in 1..MAX_IMPORT_ITEMS && lines.all(::validImportedRow))
            val list = requireNotNull(dao.list(listId))
            require(expectedShared == null || expectedShared == list.shared)
            var position = dao.listItems(listId).lastOrNull()?.position
            lines.forEach { item ->
                position = positionAfter(position)
                val row =
                    ItemRow(
                        uid(),
                        listId,
                        item.name.trim(),
                        item.quantity.trim(),
                        item.note.trim(),
                        item.checked,
                        position!!
                    )
                dao.putItem(row)
                dao.putSuggestion(
                    SuggestionRow(row.name.lowercase(java.util.Locale.ROOT), row.name, System.currentTimeMillis())
                )
                if (list.shared) queue(createItem(row))
            }
            dao.pruneSuggestions()
        }

    // The editor can outlive a remote change to the same item. Only submit
    // fields changed relative to its opening snapshot; the transaction below
    // merges those fields into the latest row. An empty string clears a field.
    suspend fun editItem(original: ItemRow, name: String, quantity: String, note: String) = patchItem(
        original.id,
        name = name.takeIf { it.trim() != original.name.trim() },
        quantity = quantity.takeIf { it.trim() != original.quantity.trim() },
        note = note.takeIf { it.trim() != original.note.trim() }
    )
    suspend fun patchItem(
        id: String,
        name: String? = null,
        quantity: String? = null,
        note: String? = null,
        checked: Boolean? = null,
        position: Int? = null
    ) = db.withTransaction {
        val old = dao.item(id) ?: return@withTransaction
        val list = dao.list(old.listId) ?: return@withTransaction
        validatePatch(name, quantity, note, position)
        val updated = old.copy(
            name = name?.trim() ?: old.name,
            quantity = quantity?.trim() ?: old.quantity,
            note = note?.trim() ?: old.note,
            checked = checked ?: old.checked,
            position = position ?: old.position
        )
        if (updated == old) return@withTransaction
        dao.putItem(updated)
        if (name != null) {
            dao.putSuggestion(
                SuggestionRow(updated.name.lowercase(java.util.Locale.ROOT), updated.name, System.currentTimeMillis())
            )
            dao.pruneSuggestions()
        }
        if (list.shared) {
            queue(mutation("item.patch", old.listId, id).put("patch", changedFields(old, updated)))
        }
    }

    private fun validatePatch(name: String?, quantity: String?, note: String?, position: Int?) {
        require(name == null || validName(name))
        require(quantity == null || validText(quantity, MAX_QUANTITY_LENGTH))
        require(note == null || validText(note, MAX_NOTE_LENGTH))
        require(position == null || position in -MAX_ITEM_POSITION..MAX_ITEM_POSITION)
    }

    private fun changedFields(old: ItemRow, updated: ItemRow): JSONObject = JSONObject().apply {
        if (updated.name != old.name) put("name", updated.name)
        if (updated.quantity != old.quantity) put("quantity", updated.quantity)
        if (updated.note != old.note) put("note", updated.note)
        if (updated.checked != old.checked) put("checked", updated.checked)
        if (updated.position != old.position) put("position", updated.position)
    }

    suspend fun deleteItem(id: String): ItemRow? = db.withTransaction {
        val row = dao.item(id) ?: return@withTransaction null
        dao.removeItem(id)
        if (dao.list(row.listId)?.shared == true) queue(mutation("item.delete", row.listId, id))
        row
    }
    suspend fun restoreItem(row: ItemRow) = db.withTransaction {
        val list = dao.list(row.listId) ?: return@withTransaction
        // A deletion is terminal in the protocol. Undo is a new item, never a resurrection.
        val restored = row.copy(id = uid())
        dao.putItem(restored)
        if (list.shared) queue(createItem(restored))
    }
    suspend fun move(id: String, direction: Int) = db.withTransaction {
        val row = dao.item(id) ?: return@withTransaction
        val list = dao.list(row.listId) ?: return@withTransaction
        val sorted = dao.listItems(row.listId).filter { it.checked == row.checked }.toMutableList()
        val idx = sorted.indexOfFirst { it.id == id }
        val to = idx + direction
        if (idx !in sorted.indices || to !in sorted.indices) return@withTransaction
        java.util.Collections.swap(sorted, idx, to)
        // Normalize only this displayed section, preserving order and field-level semantics.
        sorted.forEachIndexed { i, item ->
            val pos = (i + 1) * ITEM_POSITION_STEP
            if (item.position != pos) {
                dao.putItem(item.copy(position = pos))
                if (list.shared) {
                    queue(
                        mutation("item.patch", row.listId, item.id).put("patch", JSONObject().put("position", pos))
                    )
                }
            }
        }
    }
    suspend fun shareList(id: String) = db.withTransaction {
        require(dao.session() != null)
        val list = dao.list(id) ?: return@withTransaction
        if (list.shared) return@withTransaction
        dao.putList(list.copy(shared = true))
        queue(createList(list))
        dao.listItems(id).forEach { queue(createItem(it)) }
    }
    suspend fun pair(endpoint: String, name: String, invite: String?, enrollmentCode: String? = null) =
        network.withLock {
            require(dao.session() == null)
            val url = requireNotNull(validEndpoint(endpoint, BuildConfig.DEBUG && !BuildConfig.PILOT_MODE))
            if (BuildConfig.PILOT_MODE) require(url == BuildConfig.PILOT_ENDPOINT)
            require(validDeviceName(name))
            val body = JSONObject().put("deviceName", name.trim())
            val pilot = if (BuildConfig.PILOT_MODE) PilotPairing(dao, vault).prepare(url, invite) else null
            if (pilot != null) body.put("deviceToken", pilot.token)
            if (invite != null) {
                require(invite.matches(Regex("[0-9a-f]{64}")))
                body.put("inviteToken", invite)
            } else if (enrollmentCode != null) {
                require(enrollmentCode.matches(Regex("[0-9a-f]{64}")))
                require(url.startsWith("https://"))
                body.put("enrollmentCode", enrollmentCode)
            }
            val response = transport.call(
                url,
                if (invite ==
                    null
                ) {
                    "/v1/households"
                } else {
                    "/v1/join"
                },
                "POST",
                body = body
            )
            val token = response.getString("token")
            require(token.matches(Regex("[0-9a-f]{64}")))
            require(pilot == null || token == pilot.token)
            val role = response.getString("role")
            require(role in listOf("owner", "member"))
            db.withTransaction {
                if (pilot != null) dao.removeMeta(pilot.key)
                dao.putSession(
                    SessionRow(
                        endpoint = url,
                        householdId = response.getString("householdId"),
                        deviceId = response.getString("deviceId"),
                        role = role,
                        encryptedToken = vault.seal(token)
                    )
                )
            }
        }
    suspend fun invite(): String = network.withLock {
        val s = requireNotNull(dao.session())
        require(s.role == "owner")
        transport.call(
            s.endpoint,
            "/v1/invites",
            "POST",
            vault.open(s.encryptedToken),
            JSONObject()
        ).getString("inviteToken")
    }
    suspend fun devices(): List<DeviceMember> = network.withLock {
        val s = requireNotNull(dao.session())
        val a = transport.call(s.endpoint, "/v1/devices", "GET", vault.open(s.encryptedToken)).getJSONArray("devices")
        (0 until a.length()).map {
            a.getJSONObject(it).let { d ->
                DeviceMember(d.getString("deviceId"), d.getString("deviceName"), d.getString("role"))
            }
        }
    }
    suspend fun revoke(id: String) = network.withLock {
        require(id.matches(Regex("[0-9a-f-]{36}")))
        val s = requireNotNull(dao.session())
        require(s.role == "owner" && id != s.deviceId)
        transport.call(s.endpoint, "/v1/devices/$id", "DELETE", vault.open(s.encryptedToken))
    }
    suspend fun disconnect(remote: Boolean) = network.withLock {
        val s = dao.session() ?: return@withLock
        if (remote) {
            transport.call(
                s.endpoint,
                if (s.role ==
                    "owner"
                ) {
                    "/v1/household"
                } else {
                    "/v1/device"
                },
                "DELETE",
                vault.open(s.encryptedToken)
            )
        }
        db.withTransaction {
            // Preserve visible local data, with new IDs so a later rejoin never reuses remote IDs.
            dao.allLists().filter { it.shared }.forEach { l ->
                val newId = uid()
                val its = dao.listItems(l.id)
                dao.putList(l.copy(id = newId, shared = false))
                its.forEach { dao.putItem(it.copy(id = uid(), listId = newId)) }
                dao.removeItems(l.id)
                dao.removeList(l.id)
            }
            dao.clearOutbox()
            dao.clearProjection()
            dao.clearSession()
        }
    }
    suspend fun sync(): SyncResult = network.withLock {
        val session = dao.session() ?: return@withLock SyncResult()
        val token = vault.open(session.encryptedToken)
        // Keep a conservative batch size for the request cap, ordered by durable local sequence.
        val queued = dao.outbox(SYNC_BATCH_SIZE)
        val encoded = dao.projection().joinToString("") { it.data }
        val base = Projection.decode(
            if (encoded.isEmpty()) "{}" else String(java.util.Base64.getDecoder().decode(encoded), Charsets.UTF_8)
        )
        val update = fetchSyncPages(session, token, queued, base)
        if (update.cursor == session.cursor && update.acks.isEmpty()) return@withLock SyncResult()
        commitSync(session, base, update)
        SyncResult(update.ignored)
    }

    /** Apply server pages in cursor order to the in-memory server projection before touching Room. */
    private suspend fun fetchSyncPages(
        session: SessionRow,
        token: String,
        queued: List<OutboxRow>,
        base: Projection
    ): SyncUpdate {
        var cursor = session.cursor
        val acks = linkedSetOf<String>()
        val sent = queued.map { it.id }.toSet()
        var ignored = 0
        var body: JSONObject? = if (queued.isEmpty()) {
            null
        } else {
            JSONObject().put("after", cursor).put("mutations", JSONArray(queued.map { JSONObject(it.json) }))
        }
        var pages = 0
        do {
            val response = transport.call(
                session.endpoint,
                if (body == null) "/v1/sync?after=$cursor" else "/v1/sync",
                if (body == null) "GET" else "POST",
                token,
                body
            )
            val next = response.getLong("cursor")
            require(next >= cursor)
            val changes = response.getJSONArray("changes")
            cursor = applyChanges(base, changes, cursor, next)
            val more = response.getBoolean("hasMore")
            // Final page may advance past ignored operations, which have no visible change record.
            require(!more || (changes.length() > 0 && next == cursor))
            cursor = next
            ignored += recordAcks(response.getJSONArray("acks"), sent, acks)
            body = null
            pages++
            require(pages <= MAX_SYNC_PAGES)
            if (!more) break
        } while (true)
        require(acks.size == queued.size)
        return SyncUpdate(cursor, acks, ignored)
    }

    private fun applyChanges(base: Projection, changes: JSONArray, start: Long, next: Long): Long {
        var cursor = start
        for (i in 0 until changes.length()) {
            val change = changes.getJSONObject(i)
            val changeCursor = change.getLong("cursor")
            require(changeCursor > cursor && changeCursor <= next)
            base.apply(change.getJSONObject("mutation"))
            cursor = changeCursor
        }
        return cursor
    }

    private fun recordAcks(response: JSONArray, sent: Set<String>, acks: MutableSet<String>): Int {
        var ignored = 0
        for (i in 0 until response.length()) {
            val ack = response.getJSONObject(i)
            val id = ack.getString("id")
            require(id in sent)
            val status = ack.getString("status")
            require(status == "applied" || status == "ignored")
            if (acks.add(id) && status == "ignored") ignored++
        }
        return ignored
    }

    /** Reproject remaining outbox mutations and commit all sync state in one transaction. */
    private suspend fun commitSync(session: SessionRow, base: Projection, update: SyncUpdate) = db.withTransaction {
        val current = requireNotNull(dao.session())
        check(current.deviceId == session.deviceId && current.cursor == session.cursor)
        if (update.acks.isNotEmpty()) dao.ack(update.acks.toList())
        val optimistic = Projection.decode(base.encode())
        dao.allOutbox().forEach { optimistic.apply(JSONObject(it.json)) }
        // Local-only lists are untouched. UUID collisions fail closed rather than overwrite.
        val localIds = dao.allLists().filterNot { it.shared }.map { it.id }.toSet()
        check(optimistic.lists.keys.none { it in localIds })
        val localItems = dao.localItemIds().toSet()
        check(optimistic.items.keys.none { it in localItems })
        dao.allLists().filter { it.shared }.forEach {
            dao.removeItems(it.id)
            dao.removeList(it.id)
        }
        optimistic.lists.values.forEach { dao.putList(it) }
        optimistic.items.values.forEach { dao.putItem(it) }
        // Bound individual cursor-window rows even for large households.
        val data = java.util.Base64.getEncoder().encodeToString(base.encode().toByteArray(Charsets.UTF_8))
        dao.clearProjection()
        dao.putChunks(data.chunked(PROJECTION_CHUNK_SIZE).mapIndexed { i, chunk -> ProjectionChunk(i, chunk) })
        dao.putSession(current.copy(cursor = update.cursor))
    }

    companion object {
        fun open(context: Context): ShoppingRepository =
            ShoppingRepository(Room.databaseBuilder(context, ShoppingDatabase::class.java, "shopping.db").build())
    }
}
