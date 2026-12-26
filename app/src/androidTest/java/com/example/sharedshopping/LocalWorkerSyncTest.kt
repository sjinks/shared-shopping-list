package com.example.sharedshopping

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Two independent persisted client stores on an Android emulator, using the
 * real HTTP transport, Android Keystore and a loopback-only Workers/D1 API.
 * This is not a two-emulator UI test or a real airplane-mode test.
 */
@RunWith(AndroidJUnit4::class)
class LocalWorkerSyncTest {
    @Test fun creatorShopperConvergeAcrossOfflineReopenAndLostResponse() {
        assumeTrue(
            "Requires the explicit local Worker test flag",
            InstrumentationRegistry.getArguments().getString("localSync") == "true"
        )
        runBlocking {
            val ctx = InstrumentationRegistry.getInstrumentation().targetContext
            val endpoint = "http://10.0.2.2:8787"
            val aName = "sync-a-" + uid()
            val bName = "sync-b-" + uid()
            val aDb = Room.databaseBuilder(ctx, ShoppingDatabase::class.java, aName).build()
            var bDb = Room.databaseBuilder(ctx, ShoppingDatabase::class.java, bName).build()
            val a = ShoppingRepository(aDb)
            val bTransport = FaultTransport()
            var b = ShoppingRepository(bDb, transport = bTransport)
            try {
                // Fail if the opted-in local server is unavailable; never skip
                // or substitute the in-memory FakeServer for this round trip.
                assertTrue(HttpTransport().call(endpoint, "/v1/health", "GET").getBoolean("ok"))
                val shared = a.newList("Продукти — тест")
                val milk = a.addItem(shared, "Молоко", "2 л")
                val privateList = a.newList("Особисте — тест")
                val privateItem = a.addItem(privateList, "Локальна позиція")
                assertTrue(aDb.dao().allOutbox().isEmpty())

                a.pair(endpoint, "QA creator", null)
                b.pair(endpoint, "QA shopper", a.invite())
                val aSession = requireNotNull(aDb.dao().session())
                val bSession = requireNotNull(bDb.dao().session())
                assertEquals(aSession.householdId, bSession.householdId)
                assertNotEquals(aSession.deviceId, bSession.deviceId)
                assertEquals("owner", aSession.role)
                assertEquals("member", bSession.role)
                a.sync()
                b.sync()
                assertTrue("Pairing must not upload existing lists", bDb.dao().allLists().isEmpty())

                a.shareList(shared)
                a.sync()
                b.sync()
                assertEquals(listOf(aDb.dao().list(shared)), bDb.dao().allLists())
                assertEquals(listOf(aDb.dao().item(milk)), bDb.dao().listItems(shared))
                assertNull(bDb.dao().list(privateList))
                assertNull(bDb.dao().item(privateItem))

                // Simulate an unreachable network only for B. Both repositories
                // still use actual HTTP when their transport is available.
                bTransport.offline = true
                b.patchItem(milk, checked = true)
                val bread = b.addItem(shared, "Хліб")
                assertTrue(bDb.dao().item(milk)?.checked == true)
                assertEquals("Хліб", bDb.dao().item(bread)?.name)
                val pendingIds = bDb.dao().allOutbox().map { it.id }
                assertEquals(2, pendingIds.size)
                assertEquals("offline", runCatching { b.sync() }.exceptionOrNull()?.message)
                a.sync()
                assertFalse(aDb.dao().item(milk)!!.checked)
                assertNull(aDb.dao().item(bread))

                bDb.close()
                bDb = Room.databaseBuilder(ctx, ShoppingDatabase::class.java, bName).build()
                b = ShoppingRepository(bDb, transport = bTransport)
                assertEquals(bSession.deviceId, bDb.dao().session()?.deviceId)
                assertEquals(pendingIds, bDb.dao().allOutbox().map { it.id })
                assertTrue(bDb.dao().item(milk)?.checked == true)
                assertEquals("Хліб", bDb.dao().item(bread)?.name)
                assertEquals("offline", runCatching { b.sync() }.exceptionOrNull()?.message)

                // Lose the response after the Worker has committed the POST.
                // B must retain the same mutation IDs and retry safely.
                bTransport.offline = false
                bTransport.dropNextSyncResponse = true
                assertEquals("response lost", runCatching { b.sync() }.exceptionOrNull()?.message)
                assertEquals(pendingIds, bDb.dao().allOutbox().map { it.id })
                a.sync()
                assertTrue(aDb.dao().item(milk)?.checked == true)
                assertEquals("Хліб", aDb.dao().item(bread)?.name)

                b.sync()
                a.sync()
                b.sync()
                assertEquals(aDb.dao().listItems(shared), bDb.dao().listItems(shared))
                assertEquals(2, bDb.dao().listItems(shared).size)
                assertEquals(1, bDb.dao().listItems(shared).count { it.name == "Хліб" })
                assertTrue(bDb.dao().item(milk)?.checked == true)
                assertTrue(aDb.dao().allOutbox().isEmpty())
                assertTrue(bDb.dao().allOutbox().isEmpty())
                assertNull(bDb.dao().list(privateList))
                assertNull(bDb.dao().item(privateItem))
                assertFalse(aDb.dao().list(privateList)!!.shared)
                assertEquals("Локальна позиція", aDb.dao().item(privateItem)?.name)
                assertEquals(aDb.dao().session()?.cursor, bDb.dao().session()?.cursor)
            } finally {
                // Only synthetic local household data. Runner state is disposable.
                runCatching { a.disconnect(remote = true) }
                try {
                    bDb.close()
                } finally {
                    aDb.close()
                }
                ctx.deleteDatabase(bName)
                ctx.deleteDatabase(aName)
            }
        }
    }
}

/** Network fault injection wraps the real production HTTP implementation. */
private class FaultTransport : SyncTransport {
    private val delegate = HttpTransport()
    var offline = false
    var dropNextSyncResponse = false
    override suspend fun call(
        endpoint: String,
        path: String,
        method: String,
        token: String?,
        body: JSONObject?
    ): JSONObject {
        if (offline) throw IOException("offline")
        val result = delegate.call(endpoint, path, method, token, body)
        if (dropNextSyncResponse && path == "/v1/sync" && method == "POST") {
            dropNextSyncResponse = false
            throw IOException("response lost")
        }
        return result
    }
}
