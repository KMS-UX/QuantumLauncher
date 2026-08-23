package com.quantumos.files.storage

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.quantumos.files.viewmodel.FileItem
import java.io.File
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

    fun readText(id: String): String?
    fun writeText(id: String, content: String): Boolean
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
        return entries.map { f ->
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

    override fun readText(id: String): String? =
        resolve(id).takeIf { it.exists() && !it.isDirectory }?.runCatching { readText() }?.getOrNull()

    override fun writeText(id: String, content: String): Boolean =
        resolve(id).takeIf { it.exists() && !it.isDirectory }
            ?.runCatching { writeText(content); true }?.getOrDefault(false) ?: false

    override fun createDir(parentId: String, name: String): Boolean {
        val target = File(resolve(parentId), name)
        return if (target.exists()) false else target.mkdir()
    }

    override fun createFile(parentId: String, name: String, content: String): Boolean {
        val target = File(resolve(parentId), name)
        return if (target.exists()) false
        else runCatching { target.writeText(content); true }.getOrDefault(false)
    }

    override fun delete(id: String): Boolean =
        resolve(id).takeIf { it.exists() }?.deleteRecursively() ?: false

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
        return runCatching {
            val docId = DocumentsContract.getDocumentId(Uri.parse(id))
            DocumentFile.fromTreeUri(context, DocumentsContract.buildDocumentUriUsingTree(tree, docId))
        }.getOrNull() ?: root
    }

    override fun list(dirId: String): List<FileItem> {
        val dir = dirDoc(dirId) ?: return emptyList()
        return runCatching { dir.listFiles() }.getOrNull().orEmpty().map { d ->
            FileItem(
                name = d.name ?: "?",
                path = d.uri.toString(),
                isDirectory = d.isDirectory,
                size = d.length(),
                lastModified = d.lastModified(),
                permissions = if (d.isDirectory) "R-X" else if (d.canWrite()) "RW-" else "R--",
                integrity = integrityFor(d.name ?: ""),
            )
        }.sortedWith(compareBy({ !it.isDirectory }, { it.name }))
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

    override fun readText(id: String): String? = runCatching {
        context.contentResolver.openInputStream(Uri.parse(id))?.use {
            it.readBytes().toString(Charsets.UTF_8)
        }
    }.getOrNull()

    override fun writeText(id: String, content: String): Boolean = runCatching {
        // "wt" truncates. Without the t, a shorter edit leaves the tail of the previous content.
        context.contentResolver.openOutputStream(Uri.parse(id), "wt")?.use {
            it.write(content.toByteArray(Charsets.UTF_8))
        }
        true
    }.getOrDefault(false)

    override fun createDir(parentId: String, name: String): Boolean {
        val dir = dirDoc(parentId) ?: return false
        if (runCatching { dir.findFile(name) }.getOrNull() != null) return false
        return runCatching { dir.createDirectory(name) }.getOrNull() != null
    }

    override fun createFile(parentId: String, name: String, content: String): Boolean {
        val dir = dirDoc(parentId) ?: return false
        if (runCatching { dir.findFile(name) }.getOrNull() != null) return false
        val made = runCatching { dir.createFile("text/plain", name) }.getOrNull() ?: return false
        return writeText(made.uri.toString(), content)
    }

    override fun delete(id: String): Boolean {
        // A delete has to work for files and folders alike, and only the tree-derived handle can
        // remove a folder -- so try that form, then the single-document one.
        val d = dirDoc(id) ?: runCatching {
            DocumentFile.fromSingleUri(context, Uri.parse(id))
        }.getOrNull()
        return runCatching { d?.delete() == true }.getOrDefault(false)
    }

    override fun childId(dirId: String, name: String): String? {
        val dir = dirDoc(dirId) ?: return null
        return runCatching { dir.findFile(name) }.getOrNull()?.uri?.toString()
    }
}

// One integrity heuristic, shared, so the two roots do not drift into describing the same file
// differently. It is cosmetic telemetry flavour and has never been a real checksum -- named here
// rather than left looking like one.
private fun integrityFor(name: String): Int = when {
    name.endsWith(".txt") -> 98
    name.endsWith(".log") -> 85
    else -> 92
}
