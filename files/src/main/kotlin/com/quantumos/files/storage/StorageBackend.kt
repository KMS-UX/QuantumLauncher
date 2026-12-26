package com.quantumos.files.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.quantumos.files.viewmodel.FileItem
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import android.provider.DocumentsContract

/*
 * FILES's storage layer.
 *
 * WHAT WAS WRONG. FILES was never broken — the explorer, the terminal (`ls`/`cd`/`cat`/`create`/
 * `rm`) and the editor were all real code doing real file I/O. They were just rooted at
 * `filesDir/QUANTUM`, an app-private folder the app itself prepopulates with invented documents. So
 * every operation worked and none of them ever touched anything the Operator owned. Functional, and
 * still fiction.
 *
 * WHY AN INTERFACE RATHER THAN JUST REPOINTING THE ROOT. Real device storage on Android 11+ is not
 * reachable as a `java.io.File` path — scoped storage means shared directories are only accessible
 * through the Storage Access Framework, which is a different API surface (document URIs, not paths;
 * a tree permission, not a filesystem root). Repointing `rootDirectory` is not an option; the two
 * roots genuinely need two implementations. Everything above this interface — the explorer UI, the
 * terminal command loop, the editor, QUARK's decrypt hand-off — is written once and works on both.
 *
 * THE ARCHIVE IS KEPT, per the Director: the invented documents are in-world flavour worth having,
 * so DEVICE is an additional root rather than a replacement. FILES opens on ARCHIVE, which means
 * nothing about first launch changes and no permission is demanded before the module is useful.
 *
 * [FileItem.path] is the backend's own opaque ID: a root-relative path for ARCHIVE, a document URI
 * string for DEVICE. Nothing above this layer parses it, which is what lets the two coexist.
 */
enum class WriteResult {
    SAVED,

    /** The file still holds what it held before. */
    UNCHANGED,

    /** The file may be broken. Its old version is in ARCHIVE/RESCUED. */
    DAMAGED,
}

interface StorageBackend {
    /** Short name for the root selector. */
    val label: String

    /** False for DEVICE until the Operator has granted a tree. */
    val isAvailable: Boolean

    /** Whether this root can be written to. DEVICE trees can be read-only. */
    val isWritable: Boolean

    /** Opaque ID of the root directory. */
    fun rootId(): String

    /** Human-readable breadcrumb for [dirId]. */
    fun displayPath(dirId: String): String

    fun list(dirId: String): List<FileItem>

    /** Parent of [dirId], or null at the root — the backend owns the "do not escape" rule. */
    fun parentOf(dirId: String): String?

    /** Null when it can't be read, or isn't text. */
    fun readDocument(id: String): TextDocument?

    fun writeBytes(id: String, content: ByteArray): WriteResult
    fun createDir(parentId: String, name: String): Boolean
    fun createFile(parentId: String, name: String, content: String): Boolean
    fun delete(id: String): Boolean

    /** Resolve a child by name inside [dirId] — what `cd <name>` and `cat <name>` need. */
    fun childId(dirId: String, name: String): String?
}

// -------------------------------------------------------------------------------------------------
// ARCHIVE — the original app-private corpus, unchanged behaviour
// -------------------------------------------------------------------------------------------------

/*
 * IDs here are root-relative paths ("" is the root), exactly what `FileItem.path` already held, so
 * the archive behaves bit for bit as it did before the split.
 */
class ArchiveBackend(private val root: File) : StorageBackend {

    override val label = "ARCHIVE"
    override val isAvailable = true
    override val isWritable = true

    override fun rootId() = ""

    override fun displayPath(dirId: String) = "/QUANTUM" + if (dirId.isEmpty()) "" else "/$dirId"

    private fun resolve(id: String): File = if (id.isEmpty()) root else File(root, id)

    private fun idOf(f: File): String =
        f.canonicalPath.removePrefix(root.canonicalPath).removePrefix(File.separator)
            .replace(File.separator, "/")

    override fun list(dirId: String): List<FileItem> {
        val dir = resolve(dirId)
        val entries = dir.listFiles() ?: return emptyList()
        return entries.filterNot { SafeWrite.isUnfinished(it.name) }.map { f ->
            FileItem(
                name = f.name,
                path = idOf(f),
                isDirectory = f.isDirectory,
                size = f.length(),
                lastModified = f.lastModified(),
                permissions = if (f.isDirectory) "R-X" else "RW-",
                integrity = integrityFor(f.name),
            )
        }.sortedWith(compareBy({ !it.isDirectory }, { it.name }))
    }

    override fun parentOf(dirId: String): String? {
        if (dirId.isEmpty()) return null
        val parent = resolve(dirId).parentFile ?: return null
        // Containment check stays: an id must never walk out of the archive root.
        if (!parent.canonicalPath.startsWith(root.canonicalPath)) return null
        return idOf(parent)
    }

    override fun readDocument(id: String): TextDocument? =
        resolve(id).takeIf { it.isFile && it.length() <= TextCodec.MAX_BYTES }
            ?.runCatching { readBytes() }?.getOrNull()?.let { TextCodec.decode(it) }

    override fun writeBytes(id: String, content: ByteArray): WriteResult {
        val target = resolve(id)
        return if (target.isFile && SafeWrite.replace(target, content)) WriteResult.SAVED else WriteResult.UNCHANGED
    }

    override fun createDir(parentId: String, name: String): Boolean {
        val target = File(resolve(parentId), name)
        return if (target.exists()) false else target.mkdir()
    }

    override fun createFile(parentId: String, name: String, content: String): Boolean {
        val target = File(resolve(parentId), name)
        return if (target.exists()) false
        else SafeWrite.replace(target, content.toByteArray())
    }

    override fun delete(id: String): Boolean =
        // Never the root itself, whatever the id says.
        resolve(id).takeIf { it.exists() && it.canonicalFile != root.canonicalFile }?.deleteRecursively() ?: false

    override fun childId(dirId: String, name: String): String? =
        File(resolve(dirId), name).takeIf { it.exists() }?.let { idOf(it) }
}

// -------------------------------------------------------------------------------------------------
// DEVICE — real storage, through the Storage Access Framework
// -------------------------------------------------------------------------------------------------

/*
 * IDs here are document URI strings.
 *
 * `DocumentFile.fromTreeUri` is used rather than hand-rolled `DocumentsContract` queries: the tree
 * vs document URI distinction is genuinely easy to get wrong (a child's document URI is not derived
 * from its parent's tree URI by string manipulation), and that class exists to get it right.
 *
 * Two honest limitations, surfaced in the UI rather than hidden:
 *  - Some providers grant a READ-ONLY tree. [isWritable] reports it and the UI hides the write
 *    controls instead of offering buttons that silently fail.
 *  - `size`/`lastModified` come from the provider and some return 0. That is the provider's answer,
 *    not a bug here, and it is shown as given rather than invented.
 */
class SafBackend(
    private val context: Context,
    private val treeUri: Uri?,
    /** Where a file's old version waits while the new one is written. It's a folder in ARCHIVE. */
    private val rescueDir: File,
) : StorageBackend {

    override val label = "DEVICE"
    override val isAvailable get() = treeUri != null && rootDoc() != null
    override val isWritable get() = rootDoc()?.canWrite() == true

    private fun rootDoc(): DocumentFile? =
        treeUri?.let { runCatching { DocumentFile.fromTreeUri(context, it) }.getOrNull() }

    override fun rootId(): String = rootDoc()?.uri?.toString().orEmpty()

    override fun displayPath(dirId: String): String {
        val rootName = rootDoc()?.name ?: "DEVICE"
        if (dirId.isEmpty() || dirId == rootId()) return "/$rootName"
        val name = dirDoc(dirId)?.name ?: return "/$rootName"
        return "/$rootName/…/$name"
    }

    /*
     * Resolve any id to a DIRECTORY handle that can list and create.
     *
     * ROUND 8 FIX, and the cause of both FILES defects reported on device.
     *
     * This previously kept a `dirCache` populated only by directories seen through an earlier
     * `list()` call, falling back to `DocumentFile.fromSingleUri`. Both halves were wrong:
     *   - the cache is EMPTY after a cold start, so the DEVICE root listed but nothing under it
     *     could be reopened -- exactly "cannot reopen mount device to browse after the first run";
     *   - `fromSingleUri` cannot enumerate children OR create them, which is why folder creation
     *     only ever worked in the archive.
     *
     * The correct move is the one SAF provides: pull the document id out of the child URI and
     * rebuild it AGAINST THE TREE with `buildDocumentUriUsingTree`. A tree-derived DocumentFile can
     * enumerate and create; a single-document one cannot. No cache, no cold-start hole, any depth.
     */
    private fun dirDoc(id: String): DocumentFile? {
        val tree = treeUri ?: return null
        val root = rootDoc() ?: return null
        if (id.isEmpty() || id == rootId()) return root
        // No falling back to the root: a delete or a new file must never land on another folder.
        return runCatching {
            val docId = DocumentsContract.getDocumentId(Uri.parse(id))
            DocumentFile.fromTreeUri(context, DocumentsContract.buildDocumentUriUsingTree(tree, docId))
        }.getOrNull()
    }

    override fun list(dirId: String): List<FileItem> {
        val tree = treeUri ?: return emptyList()
        val dir = dirDoc(dirId) ?: return emptyList()
        // One question for the whole folder. DocumentFile asks five for every file in it, which
        // froze the screen on a camera folder.
        return runCatching {
            val children = childrenOf(tree, dir)
            val found = ArrayList<FileItem>()
            context.contentResolver.query(children, COLUMNS, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: "?"
                    val isDirectory = c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR
                    val canWrite = c.getInt(5) and DocumentsContract.Document.FLAG_SUPPORTS_WRITE != 0
                    found += FileItem(
                        name = name,
                        path = DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)).toString(),
                        isDirectory = isDirectory,
                        size = c.getLong(3),
                        lastModified = c.getLong(4),
                        permissions = if (isDirectory) "R-X" else if (canWrite) "RW-" else READ_ONLY,
                        integrity = integrityFor(name),
                    )
                }
            }
            found
        }.getOrNull().orEmpty().sortedWith(compareBy({ !it.isDirectory }, { it.name }))
    }

    /*
     * SAF gives a document no pointer to its parent, so the way back is recorded as the Operator
     * descends. Falling back to the root rather than null means a deep link can always get home
     * even if the trail was lost (process death mid-navigation).
     */
    private val parents = HashMap<String, String>()

    fun rememberParent(childId: String, parentId: String) {
        if (childId != parentId) parents[childId] = parentId
    }

    override fun parentOf(dirId: String): String? {
        if (dirId.isEmpty() || dirId == rootId()) return null
        return parents[dirId] ?: rootId()
    }

    override fun readDocument(id: String): TextDocument? = readBytes(id)?.let { TextCodec.decode(it) }

    /** Null when it can't be read or is too big for the editor. */
    private fun readBytes(id: String): ByteArray? = runCatching {
        context.contentResolver.openInputStream(Uri.parse(id))?.use { input ->
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            while (out.size() <= TextCodec.MAX_BYTES) {
                val n = input.read(chunk)
                if (n < 0) return@use out.toByteArray()
                out.write(chunk, 0, n)
            }
            null
        }
    }.getOrNull()

    /*
     * Shared storage has no "replace in one step": opening a file for writing empties it first. So
     * the old version goes to ARCHIVE/RESCUED before that, the new one is read back afterwards, and
     * the copy is removed only when the two agree. If the unit dies in between, the copy is there.
     */
    override fun writeBytes(id: String, content: ByteArray): WriteResult {
        val before = readBytes(id) ?: return WriteResult.UNCHANGED
        val name = runCatching { DocumentFile.fromSingleUri(context, Uri.parse(id))?.name }.getOrNull() ?: "file"
        val rescue = File(rescueDir.apply { mkdirs() }, "${System.currentTimeMillis()}-${name.takeLast(60)}")
        if (!SafeWrite.replace(rescue, before)) return WriteResult.UNCHANGED
        if (put(id, content)) {
            rescue.delete()
            return WriteResult.SAVED
        }
        if (!put(id, before)) return WriteResult.DAMAGED
        rescue.delete()
        return WriteResult.UNCHANGED
    }

    /** Writes and reads back. "wt" empties the file first, so no tail of a longer version stays. */
    private fun put(id: String, content: ByteArray): Boolean = runCatching {
        context.contentResolver.openFileDescriptor(Uri.parse(id), "wt")!!.use { file ->
            FileOutputStream(file.fileDescriptor).use {
                it.write(content)
                runCatching { it.fd.sync() } // A cloud folder hands out a pipe, which has nothing to sync.
            }
        }
        readBytes(id).contentEquals(content)
    }.getOrDefault(false)

    override fun createDir(parentId: String, name: String): Boolean {
        val dir = dirDoc(parentId) ?: return false
        if (childId(parentId, name) != null) return false
        return runCatching { dir.createDirectory(name) }.getOrNull() != null
    }

    override fun createFile(parentId: String, name: String, content: String): Boolean {
        val dir = dirDoc(parentId) ?: return false
        if (childId(parentId, name) != null) return false
        // As "text/plain", the phone adds .txt to any name with another ending.
        val made = runCatching { dir.createFile("application/octet-stream", name) }.getOrNull() ?: return false
        if (put(made.uri.toString(), content.toByteArray())) return true
        runCatching { made.delete() }
        return false
    }

    override fun delete(id: String): Boolean {
        // Never the mounted folder itself, whatever the id says.
        if (id.isEmpty() || id == rootId()) return false
        // A delete has to work for files and folders alike, and only the tree-derived handle can
        // remove a folder -- so try that form, then the single-document one.
        val d = dirDoc(id) ?: runCatching {
            DocumentFile.fromSingleUri(context, Uri.parse(id))
        }.getOrNull()
        return runCatching { d?.delete() == true }.getOrDefault(false)
    }

    override fun childId(dirId: String, name: String): String? {
        val tree = treeUri ?: return null
        val dir = dirDoc(dirId) ?: return null
        return runCatching {
            context.contentResolver.query(childrenOf(tree, dir), COLUMNS, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    if (c.getString(1) == name) {
                        return@use DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)).toString()
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun childrenOf(tree: Uri, dir: DocumentFile): Uri =
        DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getDocumentId(dir.uri))

    private companion object {
        val COLUMNS = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS,
        )
    }
}

/** What [FileItem.permissions] says for a file that can't be written. */
const val READ_ONLY = "R--"

// One integrity heuristic, shared, so the two roots do not drift into describing the same file
// differently. It is cosmetic telemetry flavour and has never been a real checksum -- named here
// rather than left looking like one.
private fun integrityFor(name: String): Int = when {
    name.endsWith(".txt") -> 98
    name.endsWith(".log") -> 85
    else -> 92
}
