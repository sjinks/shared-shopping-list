package com.example.sharedshopping

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The actual ShoppingScreen editor and model, with two independent client
 * databases and the local Worker. Explicit pulls instead of the Activity's
 * timer make the ordering deterministic and expose the pending mutation.
 */
@RunWith(AndroidJUnit4::class)
class LocalWorkerEditTest {
    @get:Rule val compose = createComposeRule()

    @Test fun editingNotePreservesRemoteQuantity() {
        assumeTrue(
            "Requires the explicit local Worker test flag",
            InstrumentationRegistry.getArguments().getString("localSync") == "true"
        )
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val endpoint = "http://10.0.2.2:8787"
        val aDb = Room.inMemoryDatabaseBuilder(ctx, ShoppingDatabase::class.java).build()
        val bDb = Room.inMemoryDatabaseBuilder(ctx, ShoppingDatabase::class.java).build()
        val a = ShoppingRepository(aDb)
        val b = ShoppingRepository(bDb)
        var model: ShoppingModel? = null
        try {
            val (shared, milk) = runBlocking {
                assertTrue(HttpTransport().call(endpoint, "/v1/health", "GET").getBoolean("ok"))
                a.seed("Synthetic groceries")
                val shared = aDb.dao().allLists().single().id
                val milk = a.addItem(shared, "Молоко", "1 л")
                a.pair(endpoint, "QA creator", null)
                b.pair(endpoint, "QA shopper", a.invite())
                a.shareList(shared)
                a.sync()
                b.sync()
                assertEquals("1 л", bDb.dao().item(milk)?.quantity)
                assertTrue(aDb.dao().allOutbox().isEmpty())
                shared to milk
            }

            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                model = ShoppingModel(ctx.applicationContext as Application, a)
            }
            val shoppingModel = requireNotNull(model)
            compose.setContent { MaterialTheme { ShoppingScreen(shoppingModel) } }
            compose.waitUntil(5000) {
                compose.onAllNodesWithTag("item-actions-$milk").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("item-actions-$milk").performClick()
            compose.onNodeWithText(ctx.getString(R.string.edit_item)).performClick()
            compose.onNodeWithTag("edit-quantity").assertTextContains("1 л")
            compose.onNodeWithTag("edit-note").performTextInput("Безлактозне")

            runBlocking {
                b.patchItem(milk, quantity = "2 л", checked = true)
                b.sync()
                a.sync()
                assertEquals("2 л", aDb.dao().item(milk)?.quantity)
                assertTrue(aDb.dao().item(milk)?.checked == true)
                assertTrue(aDb.dao().allOutbox().isEmpty())
            }
            // The first device's draft still has the original quantity.
            compose.onNodeWithTag("edit-quantity").assertTextContains("1 л")
            compose.onNodeWithTag("edit-note").assertTextContains("Безлактозне")
            compose.onNodeWithText(ctx.getString(R.string.save)).performClick()
            compose.waitUntil(5000) {
                runBlocking { aDb.dao().allOutbox().isNotEmpty() }
            }

            runBlocking {
                val mutation = JSONObject(aDb.dao().allOutbox().single().json)
                assertEquals("item.patch", mutation.getString("type"))
                assertEquals(milk, mutation.getString("itemId"))
                val patch = mutation.getJSONObject("patch")
                assertEquals("Only the note was edited", setOf("note"), patch.keys().asSequence().toSet())
                assertEquals("Безлактозне", patch.getString("note"))
                a.sync()
                b.sync()
                a.sync()
                val expected = requireNotNull(aDb.dao().item(milk))
                assertEquals("2 л", expected.quantity)
                assertEquals("Безлактозне", expected.note)
                assertTrue(expected.checked)
                assertEquals(listOf(expected), bDb.dao().listItems(shared))
                assertTrue(aDb.dao().allOutbox().isEmpty())
                assertTrue(bDb.dao().allOutbox().isEmpty())

                // Saving an untouched draft must not undo any remote edits.
                val untouched = requireNotNull(aDb.dao().item(milk))
                b.patchItem(milk, quantity = "3 л")
                b.sync()
                a.sync()
                shoppingModel.edit(untouched, untouched.name, untouched.quantity, untouched.note).join()
                assertTrue(aDb.dao().allOutbox().isEmpty())
                assertEquals("3 л", aDb.dao().item(milk)?.quantity)

                // Empty strings are explicit clears, not omitted values.
                val clearNote = requireNotNull(aDb.dao().item(milk))
                shoppingModel.edit(clearNote, clearNote.name, clearNote.quantity, "").join()
                val clear = JSONObject(aDb.dao().allOutbox().single().json).getJSONObject("patch")
                assertEquals(setOf("note"), clear.keys().asSequence().toSet())
                assertEquals("", clear.getString("note"))
                a.sync()
                b.sync()
                assertEquals("3 л", bDb.dao().item(milk)?.quantity)
                assertEquals("", bDb.dao().item(milk)?.note)
                assertTrue(bDb.dao().item(milk)?.checked == true)

                // A remote deletion remains terminal even if an editor has a draft.
                val deleted = requireNotNull(aDb.dao().item(milk))
                b.deleteItem(milk)
                b.sync()
                a.sync()
                assertNull(aDb.dao().item(milk))
                shoppingModel.edit(deleted, deleted.name, deleted.quantity, "Late note").join()
                assertNull(aDb.dao().item(milk))
                assertTrue(aDb.dao().allOutbox().isEmpty())
                a.sync()
                b.sync()
                assertNull(bDb.dao().item(milk))
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { model?.viewModelScope?.cancel() }
            runBlocking { runCatching { a.disconnect(remote = true) } }
            try {
                bDb.close()
            } finally {
                aDb.close()
            }
        }
    }
}
