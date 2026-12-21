package com.phoneuse.agent

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** A path claim made by one sub-agent. Read claims may coexist; write claims are exclusive. */
data class FileOwnershipClaim(
    val taskId: String,
    val agentId: String,
    val readPaths: Set<String> = emptySet(),
    val writePaths: Set<String> = emptySet(),
)

/** A point-in-time view used by diagnostics; it deliberately contains paths, never file contents. */
data class FileOwnershipSnapshot(
    val taskId: String,
    val agentId: String,
    val readPaths: Set<String>,
    val writePaths: Set<String>,
)

/**
 * Per-workspace file ownership registry for parallel sub-agents. The coordinator and every workspace tool adapter
 * must receive the same instance; separate instances do not coordinate with one another.
 *
 * Paths are canonicalized before admission. Equal paths and ancestor/descendant paths overlap, so claiming a
 * directory for writing also reserves every child. Multiple readers may share a path; a writer excludes readers
 * and writers. A lease is released in a finally block by the coordinator.
 *
 * This registry is an in-process coordination boundary, not an OS file lock. All workspace writes must pass through
 * the same registry and must still validate their workspace root and symlinks at the point of access.
 */
class FileOwnershipRegistry(workspaceRoot: File) {
    private data class Entry(val claim: FileOwnershipClaim)

    private val rootPath: String = try {
        require(workspaceRoot.exists() && workspaceRoot.isDirectory) { "workspace root must be an existing directory" }
        workspaceRoot.canonicalPath.let { if (it.length > 1) it.trimEnd(File.separatorChar) else it }
    } catch (e: IOException) {
        throw IllegalArgumentException("invalid workspace root", e)
    }
    private val monitor = Any()
    private val active = LinkedHashMap<String, Entry>()
    private val changed = MutableStateFlow(0L)

    /** Waits until the complete claim can be acquired atomically. Cancellation while waiting acquires nothing. */
    suspend fun acquire(claim: FileOwnershipClaim): Lease {
        val normalized = normalize(claim)
        while (true) {
            val observedChange = changed.value
            val lease = synchronized(monitor) {
                check(active[normalized.taskId] == null) { "task already owns a file lease: ${normalized.taskId}" }
                val conflict = active.values.firstOrNull { conflicts(normalized, it.claim) }
                if (conflict != null) {
                    null
                } else {
                    active[normalized.taskId] = Entry(normalized)
                    Lease(normalized.taskId) { release(normalized.taskId) }
                }
            }
            if (lease != null) return lease
            changed.first { it != observedChange }
        }
    }

    /** Non-blocking admission, useful to schedule only mutually independent tasks in the same parallel wave. */
    fun tryAcquire(claim: FileOwnershipClaim): Lease? {
        val normalized = normalize(claim)
        return synchronized(monitor) {
            check(active[normalized.taskId] == null) { "task already owns a file lease: ${normalized.taskId}" }
            if (active.values.any { conflicts(normalized, it.claim) }) return@synchronized null
            active[normalized.taskId] = Entry(normalized)
            Lease(normalized.taskId) { release(normalized.taskId) }
        }
    }

    fun snapshot(): List<FileOwnershipSnapshot> = synchronized(monitor) {
        active.values.map { entry ->
            entry.claim.let { FileOwnershipSnapshot(it.taskId, it.agentId, it.readPaths, it.writePaths) }
        }
    }

    private fun release(taskId: String) {
        synchronized(monitor) {
            if (active.remove(taskId) != null) changed.value = changed.value + 1L
        }
    }

    private fun normalize(claim: FileOwnershipClaim): FileOwnershipClaim {
        require(claim.taskId.isNotBlank()) { "taskId must not be blank" }
        require(claim.agentId.isNotBlank()) { "agentId must not be blank" }
        require(claim.readPaths.isNotEmpty() || claim.writePaths.isNotEmpty()) { "a file task must claim at least one path" }
        val writes = claim.writePaths.mapTo(LinkedHashSet(), ::canonicalPath)
        val reads = claim.readPaths.mapTo(LinkedHashSet(), ::canonicalPath).filterTo(LinkedHashSet()) { read ->
            // A write claim already grants the same task read access to that path and its children.
            writes.none { write -> overlaps(read, write) && (read == write || isWithin(read, write)) }
        }
        return FileOwnershipClaim(claim.taskId, claim.agentId, reads, writes)
    }

    private fun canonicalPath(raw: String): String {
        require(raw.isNotBlank()) { "file path must not be blank" }
        val file = File(raw)
        require(file.isAbsolute) { "file ownership paths must be absolute: $raw" }
        val canonical = try {
            file.canonicalPath
        } catch (e: IOException) {
            throw IllegalArgumentException("invalid file ownership path", e)
        }
        val normalized = if (canonical.length > 1) canonical.trimEnd(File.separatorChar) else canonical
        require(normalized == rootPath || normalized.startsWith(rootPath + File.separator)) {
            "file path is outside the assigned workspace"
        }
        return normalized
    }

    private fun conflicts(a: FileOwnershipClaim, b: FileOwnershipClaim): Boolean {
        for (write in a.writePaths) {
            if ((b.writePaths + b.readPaths).any { overlaps(write, it) }) return true
        }
        for (write in b.writePaths) {
            if (a.readPaths.any { overlaps(write, it) }) return true
        }
        return false
    }

    private fun overlaps(a: String, b: String): Boolean =
        a == b || isWithin(a, b) || isWithin(b, a)

    private fun isWithin(path: String, parent: String): Boolean =
        parent == File.separator || path.startsWith(parent + File.separator)

    class Lease internal constructor(
        val taskId: String,
        private val releaseAction: () -> Unit,
    ) : AutoCloseable {
        private val closed = AtomicBoolean(false)
        override fun close() {
            if (closed.compareAndSet(false, true)) releaseAction()
        }
    }
}
