package smallthingz.ui.email

import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import java.io.File
import java.nio.file.DirectoryStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SecureDirectoryStream
import java.util.UUID

/** App-owned cache inventory only. Never reads message payloads, secrets or arbitrary paths. */
class ManagedMailStorage(filesDir: File, cacheDir: File, private val nowMillis: () -> Long = System::currentTimeMillis) {
    enum class Category(val label: String) {
        MAILBOX("Mailbox metadata (protected)"), MESSAGES("Offline message copies"), IMAGES("Remote image cache"),
        ATTACHMENTS("Temporary attachment copies"), DRAFTS("Local drafts (protected)"), OTHER("Other managed directory data (protected)")
    }
    data class Item(val id: String, val category: Category, val label: String, val bytes: Long,
                    val modifiedMillis: Long, val removable: Boolean)
    internal data class DirectoryId(val dev: Long, val ino: Long)
    internal data class Stamp(val dev: Long, val ino: Long, val size: Long, val mode: Int, val links: Long,
                              val modified: Long, val modifiedNs: Long, val changed: Long, val changedNs: Long)
    internal data class Receipt(val file: File, val stamp: Stamp, val parents: List<Pair<File, DirectoryId>>, val item: Item)
    class Snapshot internal constructor(val items: List<Item>, val partial: Boolean,
                                        internal val owner: Any, internal val receipts: Map<String, Receipt>) {
        val totals: Map<Category, Long> = Category.entries.associateWith { category ->
            items.asSequence().filter { it.category == category }.fold(0L) { sum, item -> sum.saturated(item.bytes) }
        }
        val bytes: Long = totals.values.fold(0L) { sum, size -> sum.saturated(size) }
        companion object { private fun Long.saturated(n: Long): Long = if (n > Long.MAX_VALUE - this) Long.MAX_VALUE else this + n }
    }
    enum class DeleteResult { DELETED, CHANGED, PROTECTED, FAILED }
    private val owner = Any()
    // These anchors come exclusively from Context's private app directories.
    private val files = filesDir.canonicalFile
    private val cache = cacheDir.canonicalFile
    private val hex16 = Regex("[0-9a-f]{16}")
    private val image = Regex("[0-9a-f]{64}\\.img")
    private val export = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    private val daySeconds = 86400L
    private fun stat(file: File): StructStat? = try { Os.lstat(file.path) } catch (_: ErrnoException) { null }
    private fun own(s: StructStat) = s.st_uid == Process.myUid()
    private fun dir(s: StructStat) = own(s) && OsConstants.S_ISDIR(s.st_mode)
    private fun regular(s: StructStat) = own(s) && OsConstants.S_ISREG(s.st_mode) && s.st_nlink == 1L && s.st_size >= 0
    private fun stamp(s: StructStat) = Stamp(s.st_dev, s.st_ino, s.st_size, s.st_mode, s.st_nlink,
        s.st_mtim.tv_sec, s.st_mtim.tv_nsec, s.st_ctim.tv_sec, s.st_ctim.tv_nsec)
    private fun id(s: StructStat) = DirectoryId(s.st_dev, s.st_ino)
    // Android's public Os API has no O_DIRECTORY; nonblocking no-follow
    // open followed by immediate fstat of exact owned directory identity
    // avoids traversing a replacement file/FIFO/symlink.
    private fun oldExport(s: StructStat) = s.st_mtim.tv_sec <= nowMillis() / 1000 - daySeconds
    private fun classify(root: String, segments: List<String>, s: StructStat): Pair<Category, Boolean> {
        val leaf = segments.last()
        return when (root) {
            "bettermail-v1" -> when {
                segments.size == 1 && leaf == "latest" -> Category.MAILBOX to false
                segments.size == 2 && hex16.matches(segments[0]) &&
                    (leaf == "page" || leaf.startsWith('p') && hex16.matches(leaf.substring(1))) -> Category.MAILBOX to false
                segments.size == 2 && hex16.matches(segments[0]) && hex16.matches(leaf) -> Category.MESSAGES to true
                else -> Category.OTHER to false
            }
            "images" -> if (segments.size == 1 && image.matches(leaf)) Category.IMAGES to true else Category.OTHER to false
            "view-attachments" -> if (segments.size == 2 && export.matches(segments[0])) Category.ATTACHMENTS to oldExport(s) else Category.OTHER to false
            "bettermail-drafts-v1" -> Category.DRAFTS to false
            else -> Category.OTHER to false
        }
    }
    private fun label(category: Category, parts: List<String>): String = when (category) {
        Category.MESSAGES -> "Offline copy · ${parts.last()}"
        Category.MAILBOX -> "Mailbox index · ${parts.last()}"
        Category.IMAGES -> "Image · ${parts.last().take(16)}"
        Category.ATTACHMENTS -> parts.last()
        Category.DRAFTS -> "Local draft data"
        Category.OTHER -> "Unrecognized data"
    }

    // A bounded metadata-only scan; a partial result is explicitly marked, never an exact total.
    fun scan(): Snapshot {
        val nonce = UUID.randomUUID().toString()
        val rows = mutableListOf<Item>()
        val receipts = LinkedHashMap<String, Receipt>()
        var visited = 0
        var partial = false
        fun walk(root: String, directory: File, access: File, parts: List<String>, parents: List<Pair<File, DirectoryId>>) {
            if (parts.size >= 8 || visited >= 4096) { partial = true; return }
            try {
                val fd = Os.open(access.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or OsConstants.O_CLOEXEC or OsConstants.O_NONBLOCK, 0)
                try {
                    val pinned = Os.fstat(fd)
                    if (!dir(pinned) || id(pinned) != parents.last().second) { partial = true; return }
                    ParcelFileDescriptor.dup(fd).use { held ->
                        val anchor = File("/proc/self/fd/${held.fd}")
                        Files.newDirectoryStream(anchor.toPath()).use { entries ->
                            for (entry in entries) {
                                if (++visited > 4096) { partial = true; break }
                                val name = entry.fileName.toString()
                                val next = directory.resolve(name)
                                val pinnedChild = anchor.resolve(name)
                                val s = stat(pinnedChild)
                                if (s == null || !own(s)) { partial = true; continue }
                                val nextParts = parts + name
                                if (dir(s)) {
                                    walk(root, next, pinnedChild, nextParts, parents + (next to id(s)))
                                    continue
                                }
                                if (!OsConstants.S_ISREG(s.st_mode) || s.st_size < 0) { partial = true; continue }
                                val (category, allowed) = classify(root, nextParts, s)
                                val item = Item("$nonce:${rows.size}", category, label(category, nextParts), s.st_size,
                                    s.st_mtim.tv_sec.coerceIn(0, Long.MAX_VALUE / 1000) * 1000, allowed && regular(s))
                                rows += item
                                if (item.removable) receipts[item.id] = Receipt(next, stamp(s), parents, item)
                            }
                        }
                    }
                } finally { Os.close(fd) }
            } catch (_: Exception) { partial = true }
        }
        for ((base, root) in listOf(files to "bettermail-v1", cache to "images", cache to "view-attachments", files to "bettermail-drafts-v1")) {
            val baseStat = stat(base)
            if (baseStat == null || !dir(baseStat)) { partial = true; continue }
            val directory = base.resolve(root)
            val s = try { Os.lstat(directory.path) } catch (error: ErrnoException) {
                if (error.errno != OsConstants.ENOENT) partial = true
                continue
            }
            if (!dir(s)) { partial = true; continue }
            walk(root, directory, directory, emptyList(), listOf(base to id(baseStat), directory to id(s)))
        }
        return Snapshot(rows.toList(), partial, owner, receipts.toMap())
    }

    // Only an admitted opaque regular-file ID from this exact inventory can authorize a removal.
    // Run on the app's serialized mail worker to exclude its cache/image writers.
    // External attachment exports use unique UUID folders and only old copies are eligible.
    fun delete(snapshot: Snapshot, itemId: String): DeleteResult {
        if (snapshot.owner !== owner) return DeleteResult.PROTECTED
        val receipt = snapshot.receipts[itemId] ?: return DeleteResult.PROTECTED
        fun parentsMatch() = receipt.parents.all { (file, expected) -> stat(file)?.let { dir(it) && id(it) == expected } == true }
        if (!parentsMatch()) return DeleteResult.CHANGED
        val parent = receipt.file.parentFile ?: return DeleteResult.PROTECTED
        return try {
            // Pin the private directory and address only its original leaf via
            // our own descriptor; a renamed/replaced parent cannot redirect removal.
            val fd = Os.open(parent.path, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or OsConstants.O_CLOEXEC or OsConstants.O_NONBLOCK, 0)
            try {
                val pinned = Os.fstat(fd)
                if (!dir(pinned) || id(pinned) != receipt.parents.last().second || !parentsMatch()) return DeleteResult.CHANGED
                ParcelFileDescriptor.dup(fd).use { held ->
                    val anchor = File("/proc/self/fd/${held.fd}")
                    val leaf = anchor.resolve(receipt.file.name)
                    Files.newDirectoryStream(anchor.toPath()).use { entries ->
                        val current = stat(leaf) ?: return DeleteResult.CHANGED
                        if (!regular(current) || stamp(current) != receipt.stamp || !parentsMatch() ||
                            (receipt.item.category == Category.ATTACHMENTS && !oldExport(current))) return DeleteResult.CHANGED
                        // Prefer the public file-only relative unlink operation
                        // when the provider exposes a secure directory stream.
                        // Its directory was opened through our held descriptor,
                        // not through the potentially renamed original path.
                        // No Os.remove fallback: that API can remove an empty
                        // replacement directory. Unsupported provider is an
                        // honest failure, with the admitted item unchanged.
                        if (deleteStorageLeaf(entries, leaf.toPath().fileName)) DeleteResult.DELETED
                        else DeleteResult.FAILED
                    }
                }
            } finally { Os.close(fd) }
        } catch (_: Exception) { DeleteResult.FAILED }
    }
}


// Only the provider's directory-relative file deletion can authorize a leaf.
// A non-secure stream cannot be safely substituted by File.delete/Os.remove.
internal fun deleteStorageLeaf(entries: DirectoryStream<Path>, leaf: Path): Boolean {
    if (leaf.isAbsolute || leaf.nameCount != 1 || leaf.toString() in listOf("", ".", "..")) return false
    if (entries !is SecureDirectoryStream<*>) return false
    @Suppress("UNCHECKED_CAST")
    (entries as SecureDirectoryStream<Path>).deleteFile(leaf)
    return true
}
