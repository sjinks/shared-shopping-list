package com.example.sharedshopping

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectionTest {
    @Test fun independentFieldsAndTombstones() {
        val l = ListRow("list", "Groceries", true)
        val item = ItemRow("milk", l.id, "Milk")
        val p = Projection()
        p.apply(createList(l))
        p.apply(createItem(item))
        p.apply(mutation("item.patch", l.id, item.id).put("patch", JSONObject().put("quantity", "2 L")))
        p.apply(mutation("item.patch", l.id, item.id).put("patch", JSONObject().put("checked", true)))
        assertEquals(item.copy(quantity = "2 L", checked = true), p.items[item.id])
        p.apply(mutation("item.delete", l.id, item.id))
        p.apply(createItem(item))
        assertFalse(p.items.containsKey(item.id))
        assertTrue(Projection.decode(p.encode()).deletedItems.contains(item.id))
    }

    @Test fun listDeletePreventsPendingOverlayResurrection() {
        val l = ListRow("list", "Groceries", true)
        val p = Projection()
        p.apply(createList(l))
        p.apply(mutation("list.delete", l.id))
        p.apply(createList(l))
        p.apply(createItem(ItemRow("milk", l.id, "Milk")))
        assertTrue(p.lists.isEmpty())
        assertTrue(p.items.isEmpty())
        assertTrue(Projection.decode(p.encode()).deletedLists.contains(l.id))
    }

    @Test fun sharedTextIsBoundedAndKeepsUkrainian() {
        assertEquals(listOf("Молоко", "Хліб", "яблука"), parseSharedText("• Молоко\n- Хліб\n\nяблука"))
        assertTrue(parseSharedText("x".repeat(121)).isEmpty())
        assertTrue(parseSharedText("a".repeat(64)).isEmpty())
        assertTrue(parseSharedText(List(101) { "milk" }.joinToString("\n")).isEmpty())
    }

    @Test fun textExportRoundTripsFieldsAndCheckedState() {
        val source = listOf(
            ItemRow("i", "l", "Молоко — свіже (ферма)", "2 л", "Марка (А)", true),
            ItemRow("j", "l", "Bread", "1 pack", "Note with backslash \\ and line\nchange")
        )
        val raw = formatSharedText("Продукти", source)
        assertTrue(explicitExportHeader(raw))
        assertEquals("Продукти", possibleImportTitle(raw))
        val rows = parseImportRows(raw, skipHeading = true, formatted = true)
        assertEquals(source.map { ImportRow(it.name, it.quantity, it.note, it.checked) }, rows)
        assertTrue(
            parseImportRows(formatSharedText("Empty", emptyList()), skipHeading = true, formatted = true).isEmpty()
        )
    }

    @Test fun importedNotesAndHeadingPreviewPreserveTheirLimits() {
        val heading = "З".repeat(241)
        val note = "н".repeat(240)
        assertEquals(heading.take(240), possibleImportTitle("# $heading\n• Milk"))
        assertTrue(validImportedRow(ImportRow("Milk", note = note)))
        assertFalse(validImportedRow(ImportRow("Milk", note = note + "н")))
    }

    @Test fun plainOrLegacyTextDoesNotSilentlyLoseFirstItem() {
        val raw = "Milk\n• Bread — 2 (fresh)"
        assertFalse(explicitExportHeader(raw))
        assertEquals(listOf(ImportRow("Milk"), ImportRow("Bread — 2 (fresh)")), parseImportRows(raw))
        assertEquals(
            listOf(ImportRow("Bread", "2", "fresh")),
            parseImportRows(raw, skipHeading = true, formatted = true)
        )
        assertTrue(parseImportRows("# " + "a".repeat(64) + "\n• Bread", true, true).isEmpty())
        assertTrue(parseImportRows("Milk — token " + "b".repeat(64)).isEmpty())
    }

    @Test fun endpointRejectsInsecureProductionAndRemoteHttp() {
        assertEquals("http://10.0.2.2:8787", validEndpoint("http://10.0.2.2:8787/", true))
        assertNull(validEndpoint("http://10.0.2.2:8787", false))
        assertNull(validEndpoint("http://example.com", true))
        assertNull(validEndpoint("https://user:secret@example.com", true))
        assertNull(validEndpoint("https://example.com/path", true))
        assertEquals("https://example.com", validEndpoint("https://example.com/", false))
    }
}
