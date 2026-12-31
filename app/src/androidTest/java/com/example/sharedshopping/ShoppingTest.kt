package com.example.sharedshopping

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShoppingTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val ctx: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun quickAddCheckAndSeparateList() {
        compose.waitUntil(5000) { compose.onAllNodesWithTag("quick-add").fetchSemanticsNodes().isNotEmpty() }
        val item = "Test apples " + System.nanoTime()
        compose.onNodeWithTag("quick-add").performTextInput(item)
        compose.onNodeWithTag("add-item").performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText(item).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(item).performClick()
        // The click/import invokes an asynchronous Room write and Flow emission.
        compose.waitUntil(5000) { compose.onAllNodes(hasText(item) and isOn()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(item).assertIsOn()
        compose.onNodeWithTag("list-actions").performClick()
        compose.onNodeWithText("New list").performClick()
        val list = "Market " + System.nanoTime()
        compose.onNodeWithTag("list-name").performTextInput(list)
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText(list).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(item).assertDoesNotExist()
        compose.onNodeWithText("Your list is empty").assertIsDisplayed()
        compose.onNodeWithTag("list-progress").assertDoesNotExist()
        val selector = compose.onNodeWithTag("list-selector")
        val selectorBounds = selector.getUnclippedBoundsInRoot()
        assertTrue(selectorBounds.bottom - selectorBounds.top >= 48.dp)
        val overflow = compose.onNodeWithTag("list-actions").assertContentDescriptionEquals("List options")
        val overflowBounds = overflow.getUnclippedBoundsInRoot()
        assertTrue(overflowBounds.bottom - overflowBounds.top >= 48.dp)
        assertTrue(overflowBounds.right - overflowBounds.left >= 48.dp)
        selector.performClick()
        compose.onNodeWithText("New list").assertIsDisplayed()
    }

    @Test fun quickAddDoneUsesLatestInputBeforeRecomposition() {
        compose.waitUntil(5000) { compose.onAllNodesWithTag("quick-add").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("list-actions").performClick()
        compose.onNodeWithText("New list").performClick()
        val list = "IME " + System.nanoTime()
        compose.onNodeWithTag("list-name").performTextInput(list)
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText(list).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("quick-add").performTextInput("Mil")

        // Invoke the field's real semantics actions consecutively in one UI task,
        // with no intervening recomposition to refresh the old Done callback.
        val config = compose.onNodeWithTag("quick-add").fetchSemanticsNode().config
        val update = checkNotNull(config[SemanticsActions.SetText].action)
        val done = checkNotNull(config[SemanticsActions.OnImeAction].action)
        compose.runOnUiThread {
            assertTrue(update(AnnotatedString("Milk")))
            assertTrue(done())
        }

        val milk = hasText("Milk") and isOff()
        compose.waitUntil(5000) { compose.onAllNodes(milk).fetchSemanticsNodes().size == 1 }
        compose.onAllNodes(milk).assertCountEquals(1)
        compose.onAllNodes(hasText("Mil") and isOff()).assertCountEquals(0)
    }

    @Test fun pasteTextPreviewRequiresConfirmationAndImportsFields() {
        compose.waitUntil(5000) { compose.onAllNodesWithTag("quick-add").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("list-actions").performClick()
        compose.onNodeWithText("New list").performClick()
        val list = "Paste " + System.nanoTime()
        compose.onNodeWithTag("list-name").performTextInput(list)
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText(list).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("list-actions").performClick()
        compose.onNodeWithText("Import from text").performClick()
        val item = "Молоко " + System.nanoTime()
        compose.onNodeWithTag("import-text").performTextInput("# Source title\n✓ " + item + " — 2 л (Марка)")
        compose.onNodeWithTag("import-preview").performClick()
        compose.onNodeWithText("First line is a title: Source title").assertIsOn()
        compose.onNodeWithText("2 л · Марка").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText(item).assertDoesNotExist()
        compose.onNodeWithTag("list-actions").performClick()
        compose.onNodeWithText("Import from text").performClick()
        compose.onNodeWithTag("import-text").performTextInput("# Source title\n✓ " + item + " — 2 л (Марка)")
        compose.onNodeWithTag("import-preview").performClick()
        compose.onNodeWithTag("import-confirm").assertIsEnabled().performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText(item).fetchSemanticsNodes().isNotEmpty() }
        // The click/import invokes an asynchronous Room write and Flow emission.
        compose.waitUntil(5000) { compose.onAllNodes(hasText(item) and isOn()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(item).assertIsOn()
        compose.onNodeWithText("2 л · Марка").assertIsDisplayed()
        compose.onNodeWithText("Source title").assertDoesNotExist()
    }

    @Test fun ukrainianStringsAreLocalized() {
        val config = Configuration(ctx.resources.configuration)
        config.setLocale(java.util.Locale.forLanguageTag("uk"))
        val uk = ctx.createConfigurationContext(config)
        assertEquals("Список покупок", uk.getString(R.string.app_name))
        assertEquals("Додати", uk.getString(R.string.add_item))
        assertEquals("Що купити?", uk.getString(R.string.quick_add_label))
        assertEquals("Список порожній", uk.getString(R.string.empty_title))
        assertEquals("Параметри списку", uk.getString(R.string.list_actions))
        assertEquals("Імпортувати з тексту", uk.getString(R.string.import_from_text))
        assertEquals("Список покупок (тест)", uk.getString(R.string.app_name_preview))
    }

    @Test fun localEditingAndPendingOutboxSurviveReopen() = runBlocking {
        val name = "test-shopping-" + System.nanoTime() + ".db"
        try {
            var db = Room.databaseBuilder(ctx, ShoppingDatabase::class.java, name).build()
            val id: String
            val item: String
            var pending: String
            try {
                val r = ShoppingRepository(db, TestVault, FakeServer())
                r.seed("Groceries")
                id = db.dao().allLists().single().id
                item = r.addItem(id, "Молоко")
                r.patchItem(item, quantity = "2 л")
                r.pair("https://example.test", "Phone", null)
                r.shareList(id)
                pending = db.dao().allOutbox().first().id
                assertEquals(2, db.dao().allOutbox().size)
                assertNotEquals("a".repeat(64), db.dao().session()?.encryptedToken)
            } finally {
                db.close()
            }
            db = Room.databaseBuilder(ctx, ShoppingDatabase::class.java, name).build()
            try {
                assertEquals("2 л", db.dao().item(item)?.quantity)
                assertEquals(pending, db.dao().allOutbox().first().id)
                assertTrue(db.dao().list(id)?.shared == true)
            } finally {
                db.close()
            }
        } finally {
            ctx.deleteDatabase(name)
        }
    }

    @Test fun pilotPairingTokenSurvivesDatabaseReopenAndIsNotStoredInPlaintext() = runBlocking {
        val dbName = "test-pairing-" + System.nanoTime() + ".db"
        val endpoint = "https://pilot.example.test"
        try {
            val firstDb = Room.databaseBuilder(ctx, ShoppingDatabase::class.java, dbName).build()
            val first = try {
                PilotPairing(firstDb.dao(), KeyVault()).prepare(endpoint, null).also {
                    assertTrue(it.token.matches(Regex("[0-9a-f]{64}")))
                    assertNotEquals(it.token, firstDb.dao().meta(it.key)?.value)
                }
            } finally {
                firstDb.close()
            }
            val reopened = Room.databaseBuilder(ctx, ShoppingDatabase::class.java, dbName).build()
            try {
                val retry = PilotPairing(reopened.dao(), KeyVault()).prepare(endpoint, null)
                assertEquals(first.token, retry.token)
                val join = PilotPairing(reopened.dao(), KeyVault()).prepare(endpoint, "a".repeat(first.token.length))
                assertNotEquals(first.token, join.token)
                reopened.dao().removeMeta(first.key)
                assertNull(reopened.dao().meta(first.key))
                assertNotEquals(first.token, PilotPairing(reopened.dao(), KeyVault()).prepare(endpoint, null).token)
            } finally {
                reopened.close()
            }
        } finally {
            ctx.deleteDatabase(dbName)
        }
    }

    @Test fun importRejectsChangedSharingStateAndKeepsLocalDestinationPrivate() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ctx, ShoppingDatabase::class.java).build()
        try {
            val repo = ShoppingRepository(db, TestVault, FakeServer())
            repo.pair("https://example.test", "Owner", null)
            val local = repo.newList("Groceries")
            val shared = repo.newList("Groceries")
            repo.shareList(shared)
            val before = db.dao().allOutbox()
            val rows = listOf(ImportRow("Milk"))
            assertTrue(runCatching { repo.importItems(shared, rows, expectedShared = false) }.isFailure)
            assertTrue(db.dao().listItems(shared).isEmpty())
            assertEquals(before, db.dao().allOutbox())
            repo.importItems(local, rows, expectedShared = false)
            assertEquals("Milk", db.dao().listItems(local).single().name)
            assertEquals(before, db.dao().allOutbox())
            repo.importItems(shared, rows, expectedShared = true)
            assertEquals("Milk", db.dao().listItems(shared).single().name)
            assertEquals(before.size + 1, db.dao().allOutbox().size)
        } finally {
            db.close()
        }
    }

    @Test fun syncCooldownBlocksEveryRefreshTriggerUntilDeadline() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ctx, ShoppingDatabase::class.java).build()
        var model: ShoppingModel? = null
        val pollInterval = 8_000L
        val cooldown = 60_000L
        val server = FakeServer()
        var now = 0L
        try {
            val repo = ShoppingRepository(db, TestVault, server)
            repo.pair("https://example.test", "Owner", null)
            val active = withContext(Dispatchers.Main) {
                ShoppingModel(ctx.applicationContext as Application, repo) { now }
            }
            model = active
            withTimeout(5_000L) { active.session.filterNotNull().first() }
            server.rateLimitNext = true
            withContext(Dispatchers.Main) {
                active.refresh()
                assertEquals(SyncState.RATE_LIMITED, active.syncState.value)
                assertEquals(cooldown, active.rateLimitRemainingMillis())
                assertEquals(1, server.syncCalls)

                // A poller was already asleep; a restarted foreground loop and manual refresh
                // call the same entry point. None may send a request early.
                now = pollInterval
                active.refresh()
                now = cooldown - 1
                active.refresh()
                active.refresh()
                assertEquals(1, server.syncCalls)
                assertEquals(1L, active.rateLimitRemainingMillis())
                now = cooldown
                active.refresh()
                assertEquals(2, server.syncCalls)
                assertEquals(SyncState.DONE, active.syncState.value)
            }
        } finally {
            withContext(Dispatchers.Main) { model?.viewModelScope?.cancel() }
            db.close()
        }
    }

    @Test fun twoDevicesConvergeAndTransportRetryDoesNotDuplicate() = runBlocking {
        val aDb = Room.inMemoryDatabaseBuilder(ctx, ShoppingDatabase::class.java).build()
        val bDb = Room.inMemoryDatabaseBuilder(ctx, ShoppingDatabase::class.java).build()
        try {
            val server = FakeServer()
            val a = ShoppingRepository(aDb, TestVault, server)
            val b = ShoppingRepository(bDb, TestVault, server)
            a.pair("https://example.test", "A", null)
            b.pair("https://example.test", "B", "f".repeat(64))
            val list = a.newList("Shared")
            val item = a.addItem(list, "Milk")
            a.shareList(list)
            server.dropResponse = true
            assertTrue(runCatching { a.sync() }.isFailure)
            assertEquals(2, aDb.dao().allOutbox().size)
            a.sync()
            b.sync()
            assertEquals(1, bDb.dao().listItems(list).size)
            a.patchItem(item, quantity = "2 L")
            b.patchItem(item, checked = true)
            a.sync()
            b.sync()
            a.sync()
            assertEquals(aDb.dao().item(item), bDb.dao().item(item))
            assertEquals("2 L", bDb.dao().item(item)?.quantity)
            assertTrue(bDb.dao().item(item)?.checked == true)
            a.deleteItem(item)
            b.patchItem(item, note = "Late edit")
            a.sync()
            b.sync()
            a.sync()
            assertNull(aDb.dao().item(item))
            assertNull(bDb.dao().item(item))
            assertTrue(bDb.dao().allOutbox().isEmpty())
        } finally {
            aDb.close()
            bDb.close()
        }
    }
}
private object TestVault : TokenStore {
    override fun seal(raw: String) = "sealed:" + raw.reversed()
    override fun open(sealed: String) = sealed.removePrefix("sealed:").reversed()
}

private const val TEST_HTTP_RATE_LIMIT = 429

/** Tests transport retry and projection contract, not the production Worker implementation. */
private class FakeServer : SyncTransport {
    private val projection = Projection()
    private val log = mutableListOf<Pair<Int, JSONObject>>()
    private var sequence = 0
    private val receipts = mutableMapOf<String, Boolean>()
    private var device = 0
    var dropResponse = false
    var rateLimitNext = false
    var syncCalls = 0
        private set
    override suspend fun call(
        endpoint: String,
        path: String,
        method: String,
        token: String?,
        body: JSONObject?
    ): JSONObject {
        if (path == "/v1/households" || path == "/v1/join") {
            device++
            return JSONObject().put("householdId", "h").put("deviceId", "d" + device).put(
                "role",
                if (device ==
                    1
                ) {
                    "owner"
                } else {
                    "member"
                }
            ).put("token", if (device == 1) "a".repeat(64) else "b".repeat(64))
        }
        syncCalls++
        if (rateLimitNext) {
            rateLimitNext = false
            throw SyncException(TEST_HTTP_RATE_LIMIT)
        }
        val after = body?.getLong("after") ?: path.substringAfter("after=").toLong()
        val acks = JSONArray()
        body?.getJSONArray("mutations")?.let { ops ->
            for (i in 0 until ops.length()) {
                val op = ops.getJSONObject(i)
                val id = op.getString("id")
                val applied = receipts.getOrPut(id) {
                    val before = projection.encode()
                    projection.apply(op)
                    sequence++
                    (before != projection.encode()).also { if (it) log += sequence to op }
                }
                acks.put(JSONObject().put("id", id).put("status", if (applied) "applied" else "ignored"))
            }
        }
        if (dropResponse) {
            dropResponse = false
            throw java.io.IOException()
        }
        val changes = JSONArray()
        for ((seq, op) in log.filter {
            it.first > after
        }) {
            changes.put(JSONObject().put("cursor", seq).put("mutation", op))
        }
        return JSONObject().put("cursor", sequence).put("hasMore", false).put("changes", changes).put("acks", acks)
    }
}
