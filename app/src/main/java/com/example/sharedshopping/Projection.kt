package com.example.sharedshopping

import org.json.JSONArray
import org.json.JSONObject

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
            "list.create" -> createList(list, op)
            "list.patch" -> patchList(list, op)
            "list.delete" -> deleteList(list)
            "item.create" -> createItem(list, op)
            "item.patch" -> patchItem(list, op)
            "item.delete" -> deleteItem(list, op)
            else -> error("Unknown operation")
        }
    }

    private fun createList(list: String, op: JSONObject) {
        if (list !in deletedLists && list !in lists) lists[list] = ListRow(list, op.getString("name"), true)
    }

    private fun patchList(list: String, op: JSONObject) {
        lists[list]?.let { old ->
            val patch = op.getJSONObject("patch")
            if (patch.has("name")) lists[list] = old.copy(name = patch.getString("name"))
        }
    }

    private fun deleteList(list: String) {
        lists.remove(list)
        deletedLists.add(list)
        items.values.filter { it.listId == list }.forEach {
            deletedItems.add(it.id)
            items.remove(it.id)
        }
    }

    private fun createItem(list: String, op: JSONObject) {
        val id = op.getString("itemId")
        if (list in lists && id !in deletedItems && id !in items) {
            items[id] = ItemRow(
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

    private fun patchItem(list: String, op: JSONObject) {
        val id = op.getString("itemId")
        items[id]?.takeIf { it.listId == list }?.let { old ->
            val patch = op.getJSONObject("patch")
            items[id] = old.copy(
                name = patch.optString("name", old.name),
                quantity = patch.optString("quantity", old.quantity),
                note = patch.optString("note", old.note),
                checked = patch.optBoolean("checked", old.checked),
                position = patch.optInt("position", old.position)
            )
        }
    }

    private fun deleteItem(list: String, op: JSONObject) {
        val id = op.getString("itemId")
        if (items[id]?.listId == list) items.remove(id)
        if (list in lists) deletedItems.add(id)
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
