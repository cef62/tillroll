package app.tillroll.spike.storage

import android.content.Context
import androidx.documentfile.provider.DocumentFile

/**
 * [ExportTree] over the Storage Access Framework. The real app gets [root] from `ACTION_OPEN_DOCUMENT_TREE`
 * (`DocumentFile.fromTreeUri`); the device test uses `DocumentFile.fromFile`, which exercises this code but not
 * a real documents provider.
 *
 * ponytail: `findFile` lists the folder on every call, O(files per month) per lookup over IPC on a real provider.
 * Fine for a month folder of tens of files; cache the listing per folder if exports grow slow (step 2E).
 */
class DocumentTree(
    private val context: Context,
    private val root: DocumentFile,
) : ExportTree {
    override fun write(
        path: String,
        bytes: ByteArray,
    ) {
        val parts = path.split('/')
        var dir = root
        for (p in parts.dropLast(1)) dir = dir.findFile(p) ?: checkNotNull(dir.createDirectory(p)) { "mkdir $p" }
        val name = parts.last()
        val file = dir.findFile(name) ?: create(dir, name)
        checkNotNull(context.contentResolver.openOutputStream(file.uri, "wt")).use { it.write(bytes) }
    }

    // Providers may append an extension for the mime type (DocumentFile.fromFile always does: `x.json.json`);
    // rename back so the ADR 0006 names hold on every provider. Last write wins, as ADR 0006 expects.
    private fun create(
        dir: DocumentFile,
        name: String,
    ): DocumentFile {
        val mime = if (name.endsWith(".jpg")) "image/jpeg" else "application/json"
        val f = checkNotNull(dir.createFile(mime, name)) { "create $name" }
        if (f.name != name) check(f.renameTo(name)) { "rename ${f.name} to $name" }
        return f
    }

    override fun read(path: String): ByteArray? {
        var f: DocumentFile = root
        for (p in path.split('/')) f = f.findFile(p) ?: return null
        return context.contentResolver.openInputStream(f.uri)?.use { it.readBytes() }
    }

    override fun list(): List<String> {
        val out = mutableListOf<String>()

        fun walk(
            dir: DocumentFile,
            prefix: String,
        ) {
            for (f in dir.listFiles()) {
                if (f.isDirectory) walk(f, "$prefix${f.name}/") else out += "$prefix${f.name}"
            }
        }
        walk(root, "")
        return out
    }
}
