package com.example.sharedshopping

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.room.Room
import androidx.room.withTransaction
import java.net.HttpURLConnection
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal class SyncException(val status: Int) : Exception()
internal fun validEndpoint(raw: String, debug: Boolean): String? = runCatching {
    val uri = URI(raw.trim().trimEnd('/'))
    require(
        uri.host != null && uri.userInfo == null && uri.query == null && uri.fragment == null &&
            uri.path.isNullOrEmpty()
    )
    require(
        uri.scheme == "https" || (
            debug && uri.scheme == "http" && uri.host in listOf(
                "localhost",
                "127.0.0.1",
                "10.0.2.2"
            )
            )
    )
    uri.toASCIIString()
}.getOrNull()

internal interface TokenStore {
    fun seal(raw: String): String
    fun open(sealed: String): String
}
internal class KeyVault : TokenStore {
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "shopping_sync_token_v1"
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(
                        KeyProperties.BLOCK_MODE_GCM
                    ).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
            )
        }.generateKey()
    }
    override fun seal(raw: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(c.iv + c.doFinal(raw.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }
    override fun open(sealed: String): String {
        val b = Base64.decode(sealed, Base64.NO_WRAP)
        require(b.size > 12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b.copyOfRange(0, 12)))
        return String(c.doFinal(b.copyOfRange(12, b.size)), Charsets.UTF_8)
    }
}

internal interface SyncTransport {
    suspend fun call(
        endpoint: String,
        path: String,
        method: String,
        token: String? = null,
        body: JSONObject? = null
    ): JSONObject
}
internal class HttpTransport : SyncTransport {
    override suspend fun call(
        endpoint: String,
        path: String,
        method: String,
        token: String?,
        body: JSONObject?
    ): JSONObject = withContext(Dispatchers.IO) {
        val url = URI(endpoint + path).toURL()
        val c = url.openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 8000
            c.readTimeout = 12000
            c.instanceFollowRedirects = false
            c.setRequestProperty("Accept", "application/json")
            if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                require(bytes.size <= 128 * 1024)
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
            }
            val status = c.responseCode
            if (status !in 200..299) throw SyncException(status)
            if (status == 204) {
                JSONObject()
            } else {
                c.inputStream.use { input ->
                    val b = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        require(b.size() + n <= 2 * 1024 * 1024)
                        b.write(buf, 0, n)
                    }
                    JSONObject(b.toString("UTF-8"))
                }
            }
        } finally {
            c.disconnect()
        }
    }
}
internal data class DeviceMember(val id: String, val name: String, val role: String)
internal data class SyncResult(val ignored: Int = 0)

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
            require(validName(name) && validText(quantity, 40) && validText(note, 240))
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
    suspend fun importItems(listId: String, lines: List<ImportRow>) = db.withTransaction {
        require(lines.size in 1..100 && lines.all(::validImportedRow))
        val list = requireNotNull(dao.list(listId))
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
        require(name == null || validName(name))
        require(quantity == null || validText(quantity, 40))
        require(note == null || validText(note, 240))
        require(position == null || position in -1_000_000_000..1_000_000_000)
        val n = old.copy(
            name = name?.trim() ?: old.name,
            quantity = quantity?.trim() ?: old.quantity,
            note = note?.trim() ?: old.note,
            checked =
                checked ?: old.checked,
            position = position ?: old.position
        )
        if (n == old) return@withTransaction
        dao.putItem(n)
        if (name !=
            null
        ) {
            dao.putSuggestion(
                SuggestionRow(n.name.lowercase(java.util.Locale.ROOT), n.name, System.currentTimeMillis())
            )
            dao.pruneSuggestions()
        }
        if (list.shared) {
            val p = JSONObject()
            if (n.name != old.name) p.put("name", n.name)
            if (n.quantity != old.quantity) p.put("quantity", n.quantity)
            if (n.note != old.note) p.put("note", n.note)
            if (n.checked != old.checked) p.put("checked", n.checked)
            if (n.position != old.position) p.put("position", n.position)
            queue(mutation("item.patch", old.listId, id).put("patch", p))
        }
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
            val pos = (i + 1) * 1000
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
    suspend fun pair(endpoint: String, name: String, invite: String?) = network.withLock {
        require(dao.session() == null)
        val url = requireNotNull(validEndpoint(endpoint, BuildConfig.DEBUG))
        require(validDeviceName(name))
        val body = JSONObject().put("deviceName", name.trim())
        if (invite != null) {
            require(invite.matches(Regex("[0-9a-f]{64}")))
            body.put("inviteToken", invite)
        }
        val response = transport.call(url, if (invite == null) "/v1/households" else "/v1/join", "POST", body = body)
        val token = response.getString("token")
        require(token.matches(Regex("[0-9a-f]{64}")))
        val role = response.getString("role")
        require(role in listOf("owner", "member"))
        db.withTransaction {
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
        val s = dao.session() ?: return@withLock SyncResult()
        val token = vault.open(s.encryptedToken)
        // Conservative batch size for 128 KiB request cap, ordered by durable local sequence.
        val queued = dao.outbox(30)
        var cursor = s.cursor
        val encoded = dao.projection().joinToString("") { it.data }
        val base = Projection.decode(
            if (encoded.isEmpty()) "{}" else String(java.util.Base64.getDecoder().decode(encoded), Charsets.UTF_8)
        )
        val acks = linkedSetOf<String>()
        var ignored = 0
        var body: JSONObject? = if (queued.isEmpty()) {
            null
        } else {
            JSONObject().put("after", cursor).put(
                "mutations",
                JSONArray(
                    queued.map {
                        JSONObject(it.json)
                    }
                )
            )
        }
        var pages = 0
        do {
            val r = transport.call(
                s.endpoint,
                if (body ==
                    null
                ) {
                    "/v1/sync?after=$cursor"
                } else {
                    "/v1/sync"
                },
                if (body == null) "GET" else "POST",
                token,
                body
            )
            val next = r.getLong("cursor")
            require(next >= cursor)
            val arr = r.getJSONArray("changes")
            for (i in 0 until arr.length()) {
                val ch = arr.getJSONObject(i)
                val c = ch.getLong("cursor")
                require(c > cursor && c <= next)
                base.apply(ch.getJSONObject("mutation"))
                cursor = c
            }
            val more = r.getBoolean("hasMore")
            // Final page may advance past ignored operations, which have no visible change record.
            require(!more || (arr.length() > 0 && next == cursor))
            cursor = next
            val ack = r.getJSONArray("acks")
            val sent = queued.map { it.id }.toSet()
            for (i in 0 until ack.length()) {
                val a = ack.getJSONObject(i)
                val id = a.getString("id")
                require(id in sent)
                val status = a.getString("status")
                require(status == "applied" || status == "ignored")
                if (acks.add(id) && status == "ignored") ignored++
            }
            body = null
            pages++
            require(pages <= 500)
            if (!more) break
        } while (true)
        require(acks.size == queued.size)
        if (cursor == s.cursor && acks.isEmpty()) return@withLock SyncResult()
        db.withTransaction {
            val current = requireNotNull(dao.session())
            check(current.deviceId == s.deviceId && current.cursor == s.cursor)
            if (acks.isNotEmpty()) dao.ack(acks.toList())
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
            dao.putChunks(data.chunked(64 * 1024).mapIndexed { i, chunk -> ProjectionChunk(i, chunk) })
            dao.putSession(current.copy(cursor = cursor))
        }
        SyncResult(ignored)
    }
    companion object {
        fun open(context: Context): ShoppingRepository =
            ShoppingRepository(Room.databaseBuilder(context, ShoppingDatabase::class.java, "shopping.db").build())
    }
}
