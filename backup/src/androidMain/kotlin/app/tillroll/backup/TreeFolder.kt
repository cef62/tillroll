package app.tillroll.backup

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document

/**
 * [BackupFolder] over a Storage Access Framework tree: the [tree] URI comes from `ACTION_OPEN_DOCUMENT_TREE`, and the
 * caller keeps access across restarts with `takePersistableUriPermission`.
 *
 * Talks to `DocumentsContract` directly: one query lists a folder with every name, id and size, where `DocumentFile`
 * makes one call per child per property. Folder listings are cached, so use one instance per export or import and
 * do not change the folder from elsewhere meanwhile.
 */
class TreeFolder(
    private val resolver: ContentResolver,
    private val tree: Uri,
) : BackupFolder {
    private class Entry(
        val id: String,
        val isDir: Boolean,
        val size: Long?,
    )

    private val rootId = DocumentsContract.getTreeDocumentId(tree)

    // Folder path ("" for the root, else "2026/" or "2026/12/") -> its children by display name.
    private val listings = HashMap<String, MutableMap<String, Entry>>()

    private fun uri(id: String) = DocumentsContract.buildDocumentUriUsingTree(tree, id)

    private fun children(
        path: String,
        id: String,
    ): MutableMap<String, Entry> =
        listings.getOrPut(path) {
            val out = HashMap<String, Entry>()
            val columns =
                arrayOf(
                    Document.COLUMN_DOCUMENT_ID,
                    Document.COLUMN_DISPLAY_NAME,
                    Document.COLUMN_MIME_TYPE,
                    Document.COLUMN_SIZE,
                )
            val cursor =
                checkNotNull(
                    resolver.query(
                        DocumentsContract.buildChildDocumentsUriUsingTree(tree, id),
                        columns,
                        null,
                        null,
                        null,
                    ),
                ) {
                    "cannot list '$path' in the backup folder"
                }
            cursor.use { c ->
                // A provider still fetching (cloud folders) returns a partial list: restore would miss files and
                // export would think them gone. Fail; the user retries once the folder has loaded.
                // ponytail: no wait-and-requery; add one with a content observer if users hit this often.
                check(!c.extras.getBoolean(DocumentsContract.EXTRA_LOADING)) {
                    "the backup folder is still loading '$path': try again in a moment"
                }
                c.extras.getString(DocumentsContract.EXTRA_ERROR)?.let { error("cannot list '$path': $it") }
                while (c.moveToNext()) {
                    val isDir = c.getString(2) == Document.MIME_TYPE_DIR
                    val entry = Entry(c.getString(0), isDir, if (isDir || c.isNull(3)) null else c.getLong(3))
                    // Two documents with one name (some providers allow it): which one the layout means is unknown.
                    check(out.put(c.getString(1), entry) == null) { "two items named '$path${c.getString(1)}'" }
                }
            }
            out
        }

    /** The folder at [dirs] (path parts), created when [create] is set; null if it is missing or not a folder. */
    private fun folder(
        dirs: List<String>,
        create: Boolean,
    ): Pair<String, String>? {
        var path = ""
        var id = rootId
        for (name in dirs) {
            val siblings = children(path, id)
            val entry =
                siblings[name] ?: if (create) {
                    Entry(exact(id, Document.MIME_TYPE_DIR, name), true, null).also {
                        siblings[name] = it
                        listings["$path$name/"] = HashMap()
                    }
                } else {
                    return null
                }
            if (!entry.isDir) return null
            path += "$name/"
            id = entry.id
        }
        return path to id
    }

    private fun find(path: String): Entry? {
        val parts = path.split('/')
        val (dir, id) = folder(parts.dropLast(1), create = false) ?: return null
        return children(dir, id)[parts.last()]?.takeUnless { it.isDir }
    }

    override fun list(): Map<String, Long?> {
        val out = HashMap<String, Long?>()

        fun walk(
            path: String,
            id: String,
            depth: Int,
        ) {
            for ((name, e) in children(path, id)) {
                when {
                    !e.isDir -> out["$path$name"] = e.size
                    depth < 2 && isLayoutFolder(depth, name) -> walk("$path$name/", e.id, depth + 1)
                }
            }
        }
        walk("", rootId, 0)
        return out
    }

    override fun read(path: String): ByteArray? {
        val e = find(path) ?: return null
        return checkNotNull(resolver.openInputStream(uri(e.id))) { "cannot open $path" }.use { it.readBytes() }
    }

    override fun write(
        path: String,
        bytes: ByteArray,
    ) {
        val parts = path.split('/')
        val (dir, dirId) = checkNotNull(folder(parts.dropLast(1), create = true)) { "a file is in the way of $path" }
        val name = parts.last()
        val siblings = children(dir, dirId)
        val existing = siblings[name]
        check(existing == null || !existing.isDir) { "a folder is in the way of $path" }
        val id = existing?.id ?: create(dirId, name)
        // "wt": truncate, or a shorter file would keep the old tail.
        // ponytail: written in place, so a failure mid-write (disk full) leaves a damaged file; the root files can hold
        // entries that exist nowhere else (ADR 0120). Write to a temporary name and swap if that is ever seen.
        checkNotNull(resolver.openOutputStream(uri(id), "wt")) { "cannot write $path" }.use { it.write(bytes) }
        siblings[name] = Entry(id, false, bytes.size.toLong())
    }

    private fun create(
        dirId: String,
        name: String,
    ): String {
        val mime =
            when (name.substringAfterLast('.')) {
                "json" -> "application/json"
                "jpg" -> "image/jpeg"
                "png" -> "image/png"
                "pdf" -> "application/pdf"
                else -> "application/octet-stream"
            }
        return exact(dirId, mime, name)
    }

    /** Creates [name] in [dirId] with exactly that name, or fails and leaves nothing behind. Returns its id. */
    private fun exact(
        dirId: String,
        mime: String,
        name: String,
    ): String {
        val made =
            checkNotNull(DocumentsContract.createDocument(resolver, uri(dirId), mime, name)) { "cannot create $name" }
        // Providers may change the name (append the type's extension, add " (1)"); the layout needs it exact.
        if (displayName(made) == name) return DocumentsContract.getDocumentId(made)
        val renamed = DocumentsContract.renameDocument(resolver, made, name) ?: made
        // A rename can be refused or land on another name (" (1)" when the name is taken): never write there.
        if (displayName(renamed) != name) {
            DocumentsContract.deleteDocument(resolver, renamed)
            error("cannot create $name: the provider named it ${displayName(renamed)}")
        }
        return DocumentsContract.getDocumentId(renamed)
    }

    private fun displayName(doc: Uri): String? =
        resolver.query(doc, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    override fun delete(path: String) {
        val parts = path.split('/')
        val (dir, id) = folder(parts.dropLast(1), create = false) ?: return
        val siblings = children(dir, id)
        // Never a folder: only layout files are deleted.
        val e = siblings[parts.last()]?.takeUnless { it.isDir } ?: return
        check(DocumentsContract.deleteDocument(resolver, uri(e.id))) { "cannot delete $path" }
        siblings.remove(parts.last())
    }
}
