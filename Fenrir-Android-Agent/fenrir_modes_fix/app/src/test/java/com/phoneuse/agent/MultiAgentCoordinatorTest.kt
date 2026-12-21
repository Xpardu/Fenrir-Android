package com.phoneuse.agent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class MultiAgentCoordinatorTest {
    @Test fun readersCanShareButWriterCannotEnterUntilReadersRelease() = runTest {
        val root = Files.createTempDirectory("fenrir-ownership").toFile()
        val registry = FileOwnershipRegistry(root)
        val readerA = registry.tryAcquire(FileOwnershipClaim("read-a", "agent-a", readPaths = setOf(root.resolve("a.kt").path)))
        val readerB = registry.tryAcquire(FileOwnershipClaim("read-b", "agent-b", readPaths = setOf(root.resolve("a.kt").path)))
        assertNotNull(readerA)
        assertNotNull(readerB)
        assertNull(registry.tryAcquire(FileOwnershipClaim("write-a", "agent-c", writePaths = setOf(root.resolve("a.kt").path))))

        readerA!!.close()
        assertNull("one reader still owns the file", registry.tryAcquire(FileOwnershipClaim("write-b", "agent-c", writePaths = setOf(root.resolve("a.kt").path))))
        readerB!!.close()
        val writer = registry.tryAcquire(FileOwnershipClaim("write-c", "agent-c", writePaths = setOf(root.resolve("a.kt").path)))
        assertNotNull(writer)
        writer!!.close()
        root.deleteRecursively()
    }

    @Test fun directoryAndChildFileAreConflictingScopes() = runTest {
        val root = Files.createTempDirectory("fenrir-ownership").toFile()
        val registry = FileOwnershipRegistry(root)
        val dirLease = registry.tryAcquire(FileOwnershipClaim("directory", "agent-a", writePaths = setOf(root.path)))
        assertNotNull(dirLease)
        assertNull(registry.tryAcquire(FileOwnershipClaim("child", "agent-b", writePaths = setOf(root.resolve("src/Main.kt").path))))
        dirLease!!.close()
        val childLease = registry.tryAcquire(FileOwnershipClaim("child-2", "agent-b", writePaths = setOf(root.resolve("src/Main.kt").path)))
        assertNotNull(childLease)
        childLease!!.close()
        root.deleteRecursively()
    }

    @Test fun independentFilesRunInParallelAndSameFileIsSerialized() = runTest {
        val root = Files.createTempDirectory("fenrir-coordinator").toFile()
        val coordinator = MultiAgentCoordinator(FileOwnershipRegistry(root), maxParallel = 2)
        var active = 0
        var peak = 0
        val tasks = listOf(
            MultiAgentTask("one", "agent-1", "edit A", writePaths = setOf(root.resolve("A.kt").path)),
            MultiAgentTask("two", "agent-2", "edit B", writePaths = setOf(root.resolve("B.kt").path)),
            MultiAgentTask("three", "agent-3", "edit A after one", writePaths = setOf(root.resolve("A.kt").path)),
        )
        val results = coordinator.run(tasks) {
            active++
            peak = maxOf(peak, active)
            delay(20)
            active--
            "done:${it.id}"
        }
        assertEquals(listOf("one", "two", "three"), results.map { it.taskId })
        assertTrue(results.all { it.success })
        assertEquals("independent files overlap, same file waits", 2, peak)
        root.deleteRecursively()
    }

    @Test fun dependencyFailureSkipsDependentTaskButNotIndependentTask() = runTest {
        val root = Files.createTempDirectory("fenrir-dependencies").toFile()
        val coordinator = MultiAgentCoordinator(FileOwnershipRegistry(root), maxParallel = 2)
        val tasks = listOf(
            MultiAgentTask("bad", "agent-1", "fail", writePaths = setOf(root.resolve("a").path)),
            MultiAgentTask("dependent", "agent-2", "needs bad", writePaths = setOf(root.resolve("b").path), dependsOn = setOf("bad")),
            MultiAgentTask("independent", "agent-3", "still run", writePaths = setOf(root.resolve("c").path)),
        )
        val results = coordinator.run(tasks) { task ->
            if (task.id == "bad") error("expected test failure")
            task.id
        }
        assertFalse(results[0].success)
        assertTrue(results[1].skipped)
        assertTrue(results[2].success)
        root.deleteRecursively()
    }

    @Test fun pathOutsideWorkspaceIsRejected() = runTest {
        val root = Files.createTempDirectory("fenrir-workspace").toFile()
        val outside = Files.createTempDirectory("fenrir-outside").toFile()
        val registry = FileOwnershipRegistry(root)
        val rejected = runCatching {
            registry.tryAcquire(FileOwnershipClaim("escape", "agent-a", writePaths = setOf(outside.resolve("secret.txt").path)))
        }
        assertTrue(rejected.isFailure)
        root.deleteRecursively()
        outside.deleteRecursively()
    }

    @Test fun symlinkThatEscapesWorkspaceIsRejected() = runTest {
        val root = Files.createTempDirectory("fenrir-workspace-link").toFile()
        val outside = Files.createTempDirectory("fenrir-outside-link").toFile()
        val link = root.toPath().resolve("outside")
        Files.createSymbolicLink(link, outside.toPath())
        val registry = FileOwnershipRegistry(root)
        val rejected = runCatching {
            registry.tryAcquire(FileOwnershipClaim("symlink-escape", "agent-a", writePaths = setOf(link.resolve("secret.txt").toString())))
        }
        assertTrue(rejected.isFailure)
        root.deleteRecursively()
        outside.deleteRecursively()
    }

    @Test fun cancellationReleasesOwnershipLease() = runTest {
        val root = Files.createTempDirectory("fenrir-cancel").toFile()
        val registry = FileOwnershipRegistry(root)
        val entered = CompletableDeferred<Unit>()
        val blocker = async {
            val lease = registry.acquire(FileOwnershipClaim("cancelled", "agent-a", writePaths = setOf(root.resolve("a").path)))
            try {
                entered.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            } finally {
                lease.close()
            }
        }
        entered.await()
        blocker.cancel()
        blocker.join()
        val next = registry.tryAcquire(FileOwnershipClaim("next", "agent-b", writePaths = setOf(root.resolve("a").path)))
        assertNotNull(next)
        next!!.close()
        root.deleteRecursively()
    }
}
