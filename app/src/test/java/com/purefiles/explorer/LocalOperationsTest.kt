package com.purefiles.explorer

import com.purefiles.explorer.core.model.Conflict
import com.purefiles.explorer.core.operations.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class LocalOperationsTest {
    @get:Rule val temp = TemporaryFolder()
    private val engine get() = LocalOperations(temp.root.canonicalFile, { true })
    private val source by lazy { temp.newFile("example.txt").canonicalFile.apply { writeText("original") } }
    private val folder by lazy { temp.newFolder("dest").canonicalFile }

    private fun perform(
        action: Action = Action.COPY, file: File = source, target: File = folder,
        policy: Conflict = Conflict.ASK, operations: LocalOperations = engine,
        report: (Progress) -> Unit = {},
    ) = runBlocking { operations.perform(action, file, target, "new.txt", { policy }, report) }

    @Test fun copyAndMoveTree() {
        val tree = temp.newFolder("tree").canonicalFile
        tree.resolve("a").mkdir()
        tree.resolve("a/фото").writeBytes(byteArrayOf(1, 2, 3))
        perform(file = tree)
        assertArrayEquals(tree.resolve("a/фото").readBytes(), folder.resolve("tree/a/фото").readBytes())
        perform(Action.MOVE, tree, policy = Conflict.KEEP_BOTH)
        assertFalse(tree.exists())
        assertTrue(folder.resolve("tree (1)/a/фото").exists())
    }

    @Test fun conflictPolicies() {
        val original = folder.resolve(source.name).apply { writeText("previous") }
        assertFalse(perform(policy = Conflict.SKIP))
        perform(policy = Conflict.KEEP_BOTH)
        assertEquals("previous", original.readText())
        assertEquals("original", folder.resolve("example (1).txt").readText())
        perform(policy = Conflict.REPLACE)
        assertEquals("original", original.readText())
    }

    @Test fun cancellationPreservesBothSides() {
        source.writeBytes(ByteArray(1024 * 1024))
        val old = folder.resolve(source.name).apply { writeText("old") }
        assertThrows(CancellationException::class.java) {
            perform(policy = Conflict.REPLACE) { throw CancellationException() }
        }
        assertEquals("old", old.readText())
        assertEquals(1, folder.listFiles()!!.size)
        assertEquals(1048576L, source.length())
    }

    @Test fun refusesInvalidDestinations() {
        val tree = temp.newFolder("tree").canonicalFile
        val child = tree.resolve("inside").apply { mkdir() }
        assertThrows(InvalidDestination::class.java) { perform(Action.MOVE, tree, child) }
        assertThrows(SecurityException::class.java) { perform(target = tree.parentFile!!.parentFile!!) }
        assertTrue(child.exists())
    }

    @Test fun failuresKeepOriginal() {
        val denied = LocalOperations(temp.root, { false })
        assertThrows(SecurityException::class.java) { perform(Action.MOVE, operations = denied) }
        val full = LocalOperations(temp.root.canonicalFile, { true }, { 0L })
        assertThrows(NoSpace::class.java) { perform(operations = full) }
        assertThrows(IOException::class.java) { perform(Action.MOVE, target = folder.resolve("missing")) }
        assertEquals("original", source.readText())
        assertTrue(folder.listFiles()!!.isEmpty())
    }

    @Test fun interruptedVerificationCleansUp() {
        assertThrows(IOException::class.java) {
            perform { if (it.verifying) throw IOException() }
        }
        assertTrue(folder.listFiles()!!.isEmpty())
        assertEquals("original", source.readText())
    }

    @Test fun protectedTreeCannotBeMovedOrDeleted() {
        val android = temp.newFolder("Android").canonicalFile
        val data = android.resolve("data").apply { mkdir() }
        assertThrows(SecurityException::class.java) { perform(Action.DELETE, android) }
        assertThrows(SecurityException::class.java) { perform(Action.MOVE, data) }
        assertTrue(data.exists())
    }

    @Test fun changedDestinationIsNotReplaced() {
        val existing = folder.resolve(source.name).apply { writeText("old") }
        assertThrows(ChangedSource::class.java) {
            perform(policy = Conflict.REPLACE) { existing.writeText("modified outside the app") }
        }
        assertEquals("modified outside the app", existing.readText())
        assertEquals(1, folder.listFiles()!!.size)
    }

    @Test fun failedSecondFileCleansStagedTree() {
        val tree = temp.newFolder("tree").canonicalFile
        tree.resolve("one").writeText("one")
        tree.resolve("two").writeText("two")
        var checks = 0
        val engine = LocalOperations(temp.root.canonicalFile, { true }, {
            if (++checks == 1) Long.MAX_VALUE else 0L
        })
        assertThrows(NoSpace::class.java) { perform(file = tree, operations = engine) }
        assertTrue(folder.listFiles()!!.isEmpty())
        assertEquals(2, tree.listFiles()!!.size)
    }

    @Test fun renameAndDelete() {
        perform(Action.RENAME)
        val renamed = temp.root.resolve("new.txt").canonicalFile
        assertEquals("original", renamed.readText())
        perform(Action.DELETE, renamed)
        assertFalse(renamed.exists())
    }
}