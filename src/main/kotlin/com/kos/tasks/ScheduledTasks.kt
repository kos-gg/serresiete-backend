package com.kos.tasks

import com.kos.common.WithLogger
import com.kos.leases.Lease
import com.kos.leases.LeasesRepository
import com.kos.tasks.repository.TasksRepository
import java.time.Duration
import java.time.OffsetDateTime
import java.util.*

class ScheduledTasks(
    private val tasksService: TasksService,
    private val tasksRepository: TasksRepository,
    private val leases: LeasesRepository
) : WithLogger("scheduledTasks") {

    suspend fun runIfDue(taskType: TaskType, periodMinutes: Int): String? {
        val thisRun = UUID.randomUUID().toString()
        val lease = Lease(leases, "task:$taskType", thisRun, Duration.ofMinutes(periodMinutes.toLong()))
        if (!lease.acquireOrRenew()) {
            logger.info("Skipping {}: another run of it is in progress", taskType)
            return null
        }

        val lastExecution = tasksRepository.getLastExecution(taskType)
        if (initialDelayMinutes(lastExecution, OffsetDateTime.now(), periodMinutes) > DUE_TOLERANCE_MINUTES) {
            lease.release()
            logger.info("Skipping {}: it already ran this period", taskType)
            return null
        }

        return try {
            tasksService.runTask(taskType, null) { lease.release() }
        } catch (e: Exception) {
            lease.release()
            throw e
        }
    }

    private companion object {
        // Instances schedule the same period from slightly different starts.
        const val DUE_TOLERANCE_MINUTES = 1
    }
}
