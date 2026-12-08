package app.tillroll.spike.storage

import kotlinx.serialization.json.Json

/** A folder tree the export writes to: SAF on Android (DocumentFile), a map in tests. Paths use `/`. */
interface ExportTree {
    fun write(
        path: String,
        bytes: ByteArray,
    )

    fun read(path: String): ByteArray?

    /** Every file path under the root, recursively. */
    fun list(): List<String>
}

private val json =
    Json {
        prettyPrint = true
        encodeDefaults = true
    }

/** ADR 0006 layout: `YYYY/MM/<id>.json` and `YYYY/MM/<id>.jpg`, from the receipt's own date. */
fun folderOf(receipt: Receipt): String {
    require(Regex("""\d{4}-\d{2}-\d{2}""").matches(receipt.date)) { "bad date ${receipt.date}" }
    return receipt.date.substring(0, 4) + "/" + receipt.date.substring(5, 7)
}

fun export(
    receipts: List<Receipt>,
    image: (Receipt) -> ByteArray?,
    tree: ExportTree,
) {
    for (r in receipts) {
        val dir = folderOf(r)
        tree.write("$dir/${r.id}.json", json.encodeToString(Receipt.serializer(), r).encodeToByteArray())
        if (r.hasImage) tree.write("$dir/${r.id}.jpg", checkNotNull(image(r)) { "image missing for ${r.id}" })
    }
}

class Imported(
    val receipt: Receipt,
    val image: ByteArray?,
)

fun import(tree: ExportTree): List<Imported> =
    tree.list().filter { it.endsWith(".json") }.map { path ->
        val r = json.decodeFromString(Receipt.serializer(), checkNotNull(tree.read(path)).decodeToString())
        // The file name and folder must agree with the content, or a re-export would move or duplicate it.
        require(path == "${folderOf(r)}/${r.id}.json") { "$path does not match its receipt" }
        Imported(r, if (r.hasImage) checkNotNull(tree.read(path.removeSuffix(".json") + ".jpg")) else null)
    }

/** Every difference between two receipt sets with their images, empty when they match exactly. */
fun diff(
    expected: List<Imported>,
    actual: List<Imported>,
): List<String> {
    val a = actual.associateBy { it.receipt.id }
    val out = mutableListOf<String>()
    if (actual.size != a.size) out += "duplicate ids in actual"
    for (e in expected) {
        val got = a[e.receipt.id]
        when {
            got == null -> out += "missing ${e.receipt.id}"
            got.receipt != e.receipt -> out += "changed ${e.receipt.id}: ${e.receipt} -> ${got.receipt}"
            !(got.image contentEquals e.image) -> out += "image differs ${e.receipt.id}"
        }
    }
    val extra = a.keys - expected.map { it.receipt.id }.toSet()
    extra.forEach { out += "unexpected $it" }
    return out
}
