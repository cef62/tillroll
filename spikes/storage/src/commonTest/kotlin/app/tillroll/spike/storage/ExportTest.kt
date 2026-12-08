package app.tillroll.spike.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MapTree : ExportTree {
    val files = linkedMapOf<String, ByteArray>()

    override fun write(
        path: String,
        bytes: ByteArray,
    ) {
        files[path] = bytes.copyOf()
    }

    override fun read(path: String) = files[path]?.copyOf()

    override fun list() = files.keys.toList()
}

class ExportTest {
    private val set = syntheticReceipts(500)

    private fun exported(): MapTree =
        MapTree().also { tree ->
            export(set.map { it.receipt }, { r ->
                set
                    .first {
                        it.receipt ==
                            r
                    }.image
            }, tree)
        }

    @Test
    fun fiveHundredReceiptsRoundTripWithZeroDifferences() {
        assertEquals(emptyList(), diff(set, import(exported())))
    }

    @Test
    fun layoutIsYearMonthIdWithImagesOnlyWhenPresent() {
        val tree = exported()
        val withImage = set.count { it.image != null }
        assertEquals(500 + withImage, tree.files.size)
        assertTrue(tree.files.keys.all { Regex("""\d{4}/\d{2}/r\d{6}-[0-9a-f]+\.(json|jpg)""").matches(it) })
        assertEquals("2024/02", folderOf(set[0].receipt.copy(date = "2024-02-29")))
    }

    @Test
    fun syntheticSetCoversTheEdges() {
        val r = set.map { it.receipt }
        assertEquals(setOf("EUR", "USD"), r.map { it.currency }.toSet())
        assertTrue(listOf("2024-02-29", "2025-12-31", "2026-01-01").all { d -> r.any { it.date == d } })
        assertTrue(r.any { it.totalMinor == Long.MAX_VALUE } && r.any { it.totalMinor == Long.MIN_VALUE })
        assertTrue(r.any { it.totalMinor < 0 } && r.any { it.totalMinor == 0L })
        assertTrue(r.any { !it.hasImage } && r.any { it.note?.contains('\n') == true })
        assertEquals(500, r.map { it.id }.toSet().size)
    }

    @Test
    fun diffCatchesEveryKindOfChange() {
        val tree = exported()
        val first = set.first { it.image != null }
        val path = "${folderOf(first.receipt)}/${first.receipt.id}"
        tree.files["$path.jpg"] =
            tree.files
                .getValue("$path.jpg")
                .copyOf()
                .also { it[0] = (it[0] + 1).toByte() }
        assertEquals(listOf("image differs ${first.receipt.id}"), diff(set, import(tree)))

        val one = import(exported()).drop(1)
        assertEquals(listOf("missing ${set[0].receipt.id}"), diff(set, one))
        val changed = listOf(Imported(set[0].receipt.copy(totalMinor = 1), set[0].image)) + one
        assertEquals(1, diff(set, changed).size)
    }

    @Test
    fun importRejectsAFileInTheWrongFolder() {
        val tree = exported()
        val (path, bytes) = tree.files.entries.first { it.key.endsWith(".json") }
        tree.files.remove(path)
        tree.files["1999/01/" + path.substringAfterLast('/')] = bytes
        assertFailsWith<IllegalArgumentException> { import(tree) }
    }
}
