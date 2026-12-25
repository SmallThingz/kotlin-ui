package smallthingz.ui.email

import android.system.Os
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ManagedMailStorageIntegrationTest {
    @Test fun nonSecureDirectoryProviderCannotDelete() {
        val unsupported = object : java.nio.file.DirectoryStream<java.nio.file.Path> {
            override fun iterator(): MutableIterator<java.nio.file.Path> = mutableListOf<java.nio.file.Path>().iterator()
            override fun close() {}
        }
        assertFalse(deleteStorageLeaf(unsupported, java.nio.file.Paths.get("eligible-file")))
        assertFalse(deleteStorageLeaf(unsupported, java.nio.file.Paths.get("..")))
    }

    @Test fun exactInventoryProtectionAndDeletionReceipt() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val isolated = context.cacheDir.resolve("storage-fixture-${UUID.randomUUID()}")
        assertTrue(isolated.mkdir())
        try {
            val files = isolated.resolve("files").apply { assertTrue(mkdir()) }
            val cache = isolated.resolve("cache").apply { assertTrue(mkdir()) }
            fun fixture(base: File, path: String, bytes: String): File = base.resolve(path).apply {
                assertTrue(parentFile!!.isDirectory || parentFile!!.mkdirs())
                writeText(bytes)
            }
            val account = "0123456789abcdef"
            val message = fixture(files, "bettermail-v1/$account/1111111111111111", "offline")
            val page = fixture(files, "bettermail-v1/$account/page", "metadata")
            val draft = fixture(files, "bettermail-drafts-v1/draft", "draft")
            val unknown = fixture(files, "bettermail-v1/$account/unrecognized", "unknown")
            val unrelated = fixture(files, "unrelated-data", "do not list")
            val image = fixture(cache, "images/${"a".repeat(64)}.img", "image")
            val old = fixture(cache, "view-attachments/00000000-0000-0000-0000-000000000001/old.txt", "old")
            val recent = fixture(cache, "view-attachments/00000000-0000-0000-0000-000000000002/recent.txt", "recent")
            val now = System.currentTimeMillis()
            assertTrue(old.setLastModified(now - 172800000L))
            // A symlink to unrelated data is never followed or admitted.
            Os.symlink(unrelated.path, cache.resolve("images/${"b".repeat(64)}.img").path)
            val storage = ManagedMailStorage(files, cache) { now }
            val snapshot = storage.scan()
            assertTrue(snapshot.partial)
            assertEquals(7L, snapshot.totals[ManagedMailStorage.Category.MESSAGES])
            assertEquals(8L, snapshot.totals[ManagedMailStorage.Category.MAILBOX])
            assertEquals(5L, snapshot.totals[ManagedMailStorage.Category.DRAFTS])
            assertEquals(5L, snapshot.totals[ManagedMailStorage.Category.IMAGES])
            assertEquals(9L, snapshot.totals[ManagedMailStorage.Category.ATTACHMENTS])
            assertEquals(7L, snapshot.totals[ManagedMailStorage.Category.OTHER])
            assertEquals(3, snapshot.items.count { it.removable })
            val msg = snapshot.items.single { it.category == ManagedMailStorage.Category.MESSAGES }
            val img = snapshot.items.single { it.category == ManagedMailStorage.Category.IMAGES }
            val oldItem = snapshot.items.single { it.label == "old.txt" }
            val recentItem = snapshot.items.single { it.label == "recent.txt" }
            assertEquals(ManagedMailStorage.DeleteResult.PROTECTED, storage.delete(snapshot, page.path))
            assertEquals(ManagedMailStorage.DeleteResult.PROTECTED, storage.delete(snapshot, recentItem.id))
            assertEquals(ManagedMailStorage.DeleteResult.PROTECTED, ManagedMailStorage(files, cache).delete(snapshot, msg.id))
            // Same path now contains a different inode; stale receipt cannot unlink it.
            val held = message.resolveSibling("old-inode")
            assertTrue(message.renameTo(held)); message.writeText("new copy")
            assertEquals(ManagedMailStorage.DeleteResult.CHANGED, storage.delete(snapshot, msg.id))
            assertEquals("new copy", message.readText())
            // Rename/replace parent while retaining the original file and a decoy.
            val images = image.parentFile!!
            val moved = images.resolveSibling("images-held")
            assertTrue(images.renameTo(moved)); assertTrue(images.mkdir()); image.writeText("decoy")
            assertEquals(ManagedMailStorage.DeleteResult.CHANGED, storage.delete(snapshot, img.id))
            assertEquals("decoy", image.readText())
            assertEquals("image", moved.resolve(image.name).readText())
            assertEquals(ManagedMailStorage.DeleteResult.DELETED, storage.delete(snapshot, oldItem.id))
            assertFalse(old.exists()); assertEquals("recent", recent.readText())
            val current = storage.scan()
            val copy = current.items.single { it.category == ManagedMailStorage.Category.MESSAGES }
            // The public remove API must never admit a replacement directory,
            // even if it is empty and has precisely the eligible old filename.
            val newer = message.resolveSibling("next-inode")
            assertTrue(message.renameTo(newer)); assertTrue(message.mkdir())
            assertEquals(ManagedMailStorage.DeleteResult.CHANGED, storage.delete(current, copy.id))
            assertTrue(message.isDirectory); assertEquals("new copy", newer.readText())
            assertTrue(message.delete())
            Os.symlink(unrelated.path, message.path)
            assertEquals(ManagedMailStorage.DeleteResult.CHANGED, storage.delete(current, copy.id))
            assertEquals("do not list", unrelated.readText()); assertTrue(java.nio.file.Files.isSymbolicLink(message.toPath()))
            Os.remove(message.path)
            // Public SDK FIFO fixture; no file read or blocking open.
            Os.mkfifo(message.path, 384) // owner rw
            assertEquals(ManagedMailStorage.DeleteResult.CHANGED, storage.delete(current, copy.id))
            assertTrue(android.system.OsConstants.S_ISFIFO(Os.lstat(message.path).st_mode))
            Os.remove(message.path)
            assertTrue(newer.renameTo(message))
            val restored = storage.scan()
            val restoredCopy = restored.items.single { it.category == ManagedMailStorage.Category.MESSAGES }
            assertEquals(ManagedMailStorage.DeleteResult.DELETED, storage.delete(restored, restoredCopy.id))
            assertFalse(message.exists()); assertEquals("offline", held.readText())
            assertEquals("metadata", page.readText()); assertEquals("draft", draft.readText())
            assertEquals("unknown", unknown.readText()); assertEquals("do not list", unrelated.readText())
        } finally {
            // Remove only the uniquely owned fixture, unlinking our symlink
            // explicitly before the ordinary recursive test-directory cleanup.
            val link = isolated.resolve("cache/images-held/${"b".repeat(64)}.img")
            val initial = isolated.resolve("cache/images/${"b".repeat(64)}.img")
            for (candidate in listOf(link, initial)) runCatching { Os.remove(candidate.path) }
            isolated.deleteRecursively()
        }
    }
}
