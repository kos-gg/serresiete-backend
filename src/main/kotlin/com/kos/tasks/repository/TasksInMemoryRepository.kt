package com.kos.tasks.repository

import com.kos.common.InMemoryRepository
import com.kos.tasks.GetTasksQuery
import com.kos.tasks.Task
import com.kos.tasks.TaskType
import java.time.OffsetDateTime

class TasksInMemoryRepository : TasksRepository, InMemoryRepository {
    private val tasks: MutableList<Task> = mutableListOf()

    override suspend fun insertTask(task: Task) {
        tasks.add(task)
    }

    override suspend fun updateTask(task: Task) {
        val index = tasks.indexOfFirst { it.id == task.id }
        if (index != -1) tasks[index] = task
    }

    override suspend fun getTasks(query: GetTasksQuery): Pair<Int?, List<Task>> {
        val filtered = tasks.toList()
            .filter { query.type == null || it.type == query.type }
            .filter { query.statuses == null || it.taskStatus.status in query.statuses }
            .sortedWith(compareByDescending<Task> { it.inserted }.thenBy { it.id })
        val paged = query.limit?.let { filtered.drop(((query.page ?: 1) - 1) * it).take(it) } ?: filtered
        return Pair(if (query.includeMetadata) filtered.size else null, paged)
    }

    override suspend fun getTask(id: String): Task? {
        return tasks.find { it.id == id }
    }

    override suspend fun deleteOldTasks(olderThanDays: Long): Int {
        val daysAgo = OffsetDateTime.now().minusDays(olderThanDays)
        val deletedTasks = tasks.count { it.inserted < daysAgo }

        tasks.removeAll { it.inserted < daysAgo }

        return deletedTasks
    }

    override suspend fun getLastExecution(taskType: TaskType): Task? =
        tasks.toList().sortedByDescending { it.inserted }.firstOrNull { it.type == taskType }

    override suspend fun state(): List<Task> = tasks

    override suspend fun withState(initialState: List<Task>): TasksRepository {
        tasks.addAll(initialState)
        return this
    }

    override fun clear() {
        tasks.clear()
    }
}