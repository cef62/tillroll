package app.tillroll.backup

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File

/**
 * A documents provider over `filesDir/saf`, for the device tests: document ids are paths below that folder. Like
 * `DocumentFile.fromFile` and some real providers, it appends the type's extension to every new file's name
 * (`x.json` becomes `x.json.json`), so [TreeFolder]'s rename-back runs on every create.
 */
class TestDocumentsProvider : DocumentsProvider() {
    private val base get() = File(checkNotNull(context).filesDir, "saf")

    private fun file(id: String) = File(base, id)

    private fun id(f: File) = f.relativeTo(base).path

    override fun onCreate() = true

    override fun queryRoots(projection: Array<out String>?): Cursor =
        MatrixCursor(
            projection ?: arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_FLAGS, Root.COLUMN_TITLE),
        ).apply {
            newRow()
                .add(Root.COLUMN_ROOT_ID, "root")
                .add(Root.COLUMN_DOCUMENT_ID, "")
                .add(Root.COLUMN_FLAGS, Root.FLAG_SUPPORTS_CREATE or Root.FLAG_SUPPORTS_IS_CHILD)
                .add(Root.COLUMN_TITLE, "test")
        }

    private fun MatrixCursor.row(f: File) {
        val dir = f.isDirectory
        newRow()
            .add(Document.COLUMN_DOCUMENT_ID, id(f))
            .add(Document.COLUMN_DISPLAY_NAME, f.name)
            .add(Document.COLUMN_MIME_TYPE, if (dir) Document.MIME_TYPE_DIR else "application/octet-stream")
            .add(Document.COLUMN_SIZE, if (dir) null else f.length())
            .add(
                Document.COLUMN_FLAGS,
                Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME or
                    if (dir) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE,
            ).add(Document.COLUMN_LAST_MODIFIED, f.lastModified())
    }

    private fun cursor(projection: Array<out String>?) = MatrixCursor(projection ?: COLUMNS)

    override fun queryDocument(
        documentId: String,
        projection: Array<out String>?,
    ): Cursor = cursor(projection).apply { row(file(documentId)) }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?,
    ): Cursor = cursor(projection).apply { file(parentDocumentId).listFiles()?.forEach { row(it) } }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?,
    ): ParcelFileDescriptor = ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))

    override fun createDocument(
        parentDocumentId: String,
        mimeType: String,
        displayName: String,
    ): String {
        val dir = mimeType == Document.MIME_TYPE_DIR
        val f = File(file(parentDocumentId), if (dir) displayName else "$displayName.${mimeType.substringAfter('/')}")
        check(if (dir) f.mkdirs() else f.createNewFile()) { "cannot create $f" }
        return id(f)
    }

    override fun renameDocument(
        documentId: String,
        displayName: String,
    ): String {
        val from = file(documentId)
        val to = File(from.parentFile, displayName)
        check(!to.exists() && from.renameTo(to)) { "cannot rename $from to $displayName" }
        return id(to)
    }

    override fun deleteDocument(documentId: String) {
        check(file(documentId).deleteRecursively()) { "cannot delete $documentId" }
    }

    override fun isChildDocument(
        parentDocumentId: String,
        documentId: String,
    ) = documentId.startsWith("$parentDocumentId/")

    companion object {
        const val AUTHORITY = "app.tillroll.backup.test.documents"

        private val COLUMNS =
            arrayOf(
                Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_MIME_TYPE,
                Document.COLUMN_SIZE,
                Document.COLUMN_FLAGS,
                Document.COLUMN_LAST_MODIFIED,
            )
    }
}
