package app.tillroll.backup

/**
 * The folder the user picked for the export (ADR 0051 layout). Paths are relative and `/`-separated, e.g.
 * `2026/12/<id>.json`. On Android this is [TreeFolder] over the Storage Access Framework; tests use a map.
 *
 * Calls block on I/O: [Backup] makes them on `Dispatchers.IO`.
 */
interface BackupFolder {
    /**
     * The files of the layout with their size in bytes (null when the provider does not report it): files at the root
     * and in `YYYY/MM` folders. Other folders are not walked, so picking a large folder does not list all of it.
     */
    fun list(): Map<String, Long?>

    /** The file's bytes, or null if there is no such file. */
    fun read(path: String): ByteArray?

    /** Creates or replaces the file, creating its folders. */
    fun write(
        path: String,
        bytes: ByteArray,
    )

    fun delete(path: String)
}

/** Whether a folder name is part of the layout: a four-digit year, then a two-digit month. */
internal fun isLayoutFolder(
    depth: Int,
    name: String,
): Boolean = name.length == (if (depth == 0) 4 else 2) && name.all { it in '0'..'9' }
