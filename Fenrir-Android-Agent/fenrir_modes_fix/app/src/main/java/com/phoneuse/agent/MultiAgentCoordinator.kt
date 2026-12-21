package com.phoneuse.agent

import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope

/** A bounded sub-task. Every path is absolute and must be inside the selected workspace root. */
data class MultiAgentTask(
    val id: String,
    val agentId: String,
    val objective: String,
    val readPaths: Set<String> = emptySet(),
    val writePaths: Set<String> = emptySet(),
    val dependsOn: Set<String> = emptySet(),
)

data class MultiAgentResult(
    val taskId: String,
    val agentId: String,
    val success: Boolean,
    val output: String,
    val skipped: Boolean = false,
)

/** The implementation must create an isolated model conversation and a task-scoped tool context per call. */
fun interface MultiAgentWorker {
    suspend fun run(task: MultiAgentTask): String
}

/**
 * Coordinates independent sub-agents in conflict-free waves. A task that owns `src/` cannot run beside a task
 * that owns `src/Main.kt`; unrelated paths can. Failed workers are reported without cancelling sibling workers.
 * Dependencies are completed in earlier waves. This class does not grant tools: the worker must enforce each task's
 * read/write scope and must not share the phone automation ToolExecutor between concurrent workers.
 */
class MultiAgentCoordinator(
    private val ownership: FileOwnershipRegistry,
    private val maxParallel: Int = DEFAULT_MAX_PARALLEL,
) {
    init {
        require(maxParallel in 1..MAX_PARALLEL_LIMIT) { "maxParallel must be between 1 and $MAX_PARALLEL_LIMIT" }
    }

    suspend fun run(tasks: List<MultiAgentTask>, worker: MultiAgentWorker): List<MultiAgentResult> {
        validate(tasks)
        if (tasks.isEmpty()) return emptyList()
        require(tasks.size <= MAX_TASKS_PER_RUN) { "too many sub-agent tasks; limit is $MAX_TASKS_PER_RUN" }

        val pending = tasks.toMutableList()
        val results = LinkedHashMap<String, MultiAgentResult>()

        while (pending.isNotEmpty()) {
            val ready = pending.filter { task -> task.dependsOn.all { it in results } }
            check(ready.isNotEmpty()) { "multi-agent dependency cycle" }

            // A failed prerequisite blocks dependent work; it never silently proceeds on partial output.
            val blocked = ready.filter { task -> task.dependsOn.any { results[it]?.success != true } }
            blocked.forEach { task ->
                results[task.id] = MultiAgentResult(task.id, task.agentId, false, "dependency failed; task not started", skipped = true)
                pending.remove(task)
            }

            val candidates = pending.filter { it in ready }
            if (candidates.isEmpty()) continue
            val (wave, leases) = chooseConflictFreeWave(candidates)
            check(wave.isNotEmpty()) { "no runnable multi-agent task" }

            val waveResults = try {
                supervisorScope {
                    wave.map { task ->
                        async { runWithLease(task, leases.getValue(task.id), worker) }
                    }.map { it.await() }
                }
            } finally {
                // Also covers cancellation before a scheduled child coroutine gets its first instruction.
                leases.values.forEach { it.close() }
            }
            waveResults.forEach { results[it.taskId] = it }
            pending.removeAll(wave.toSet())
        }

        return tasks.map { results.getValue(it.id) }
    }

    private suspend fun chooseConflictFreeWave(
        candidates: List<MultiAgentTask>,
    ): Pair<List<MultiAgentTask>, Map<String, FileOwnershipRegistry.Lease>> {
        val wave = ArrayList<MultiAgentTask>(maxParallel)
        val leases = LinkedHashMap<String, FileOwnershipRegistry.Lease>()
        for (candidate in candidates) {
            if (wave.size == maxParallel) break
            val claim = FileOwnershipClaim(candidate.id, candidate.agentId, candidate.readPaths, candidate.writePaths)
            val lease = ownership.tryAcquire(claim) ?: continue
            // Reserve before launching the wave so another coordinator cannot claim the same file in the gap.
            leases[candidate.id] = lease
            wave += candidate
        }
        // Another coordinator may temporarily own every candidate. Wait on the first ready task rather than
        // failing or spinning; once admitted, it will run alone until a later scheduling pass.
        if (wave.isEmpty() && candidates.isNotEmpty()) {
            val first = candidates.first()
            val lease = ownership.acquire(FileOwnershipClaim(first.id, first.agentId, first.readPaths, first.writePaths))
            leases[first.id] = lease
            wave += first
        }
        return wave to leases
    }

    private suspend fun runWithLease(
        task: MultiAgentTask,
        lease: FileOwnershipRegistry.Lease,
        worker: MultiAgentWorker,
    ): MultiAgentResult {
        try {
            return MultiAgentResult(task.id, task.agentId, true, worker.run(task))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            return MultiAgentResult(task.id, task.agentId, false, "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
        } finally {
            lease.close()
        }
    }

    private fun validate(tasks: List<MultiAgentTask>) {
        require(tasks.map { it.id }.distinct().size == tasks.size) { "multi-agent task ids must be unique" }
        val ids = tasks.mapTo(HashSet()) { it.id }
        tasks.forEach { task ->
            require(task.id.isNotBlank() && task.agentId.isNotBlank() && task.objective.isNotBlank()) { "task identity and objective are required" }
            require(task.dependsOn.none { it == task.id }) { "a task cannot depend on itself" }
            require(task.dependsOn.all { it in ids }) { "task dependency does not exist: ${task.id}" }
            require(task.readPaths.isNotEmpty() || task.writePaths.isNotEmpty()) { "task must claim at least one path: ${task.id}" }
        }
    }

    companion object {
        const val DEFAULT_MAX_PARALLEL = 2
        const val MAX_PARALLEL_LIMIT = 3
        const val MAX_TASKS_PER_RUN = 12
    }
}
