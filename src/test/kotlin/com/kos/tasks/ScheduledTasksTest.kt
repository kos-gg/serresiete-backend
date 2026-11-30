package com.kos.tasks

import arrow.core.Either
import com.kos.leases.LeasesInMemoryRepository
import com.kos.tasks.TasksTestHelper.task
import com.kos.tasks.repository.TasksInMemoryRepository
import com.kos.tasks.runners.TaskRunner
import com.kos.tasks.runners.TaskRunnerProvider
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.time.Duration
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScheduledTasksTest {

    private val type = TaskType.CACHE_WOW_DATA_TASK
    private val period = 120
    private val tasksRepo = TasksInMemoryRepository()
    private val leases = LeasesInMemoryRepository()
    private val finish = CompletableDeferred<Unit>()
    private val runner = mockk<TaskRunner>().also {
        every { it.type } returns type
        coEvery { it.run(any()) } coAnswers { finish.await(); Either.Right(TaskCompleted()) }
    }
    private val tasksService = TasksService(tasksRepo, TaskRunnerProvider(listOf(runner)))

    // Two instances share the tasks table and the leases.
    private val scheduledTasks = ScheduledTasks(tasksService, tasksRepo, leases)
    private val otherInstance = ScheduledTasks(tasksService, tasksRepo, leases)

    @Test
    fun `a task that never ran runs`() = runBlocking {
        assertNotNull(scheduledTasks.runIfDue(type, period))
        finish.complete(Unit)
    }

    @Test
    fun `a task does not run while another run of it is in progress, here or in another instance`() = runBlocking {
        assertNotNull(scheduledTasks.runIfDue(type, period))

        assertNull(scheduledTasks.runIfDue(type, period))
        assertNull(otherInstance.runIfDue(type, period))
        finish.complete(Unit)
    }

    @Test
    fun `a task that already ran this period does not run again`() = runBlocking {
        tasksRepo.withState(listOf(task(OffsetDateTime.now().minusMinutes(30))))

        assertNull(otherInstance.runIfDue(type, period))
        assertTrue(leases.tryAcquire("task:$type", "someone-else", Duration.ofMinutes(1)), "the lease is released")
    }

    @Test
    fun `a task whose period has passed runs`() = runBlocking {
        tasksRepo.withState(listOf(task(OffsetDateTime.now().minusMinutes(period.toLong()))))

        assertNotNull(scheduledTasks.runIfDue(type, period))
        finish.complete(Unit)
    }

    @Test
    fun `a task whose last run was interrupted runs again`() = runBlocking {
        tasksRepo.withState(
            listOf(
                task(OffsetDateTime.now().minusMinutes(5)).copy(
                    taskStatus = TaskStatus(Status.ERROR),
                    error = TaskError(null, INTERRUPTED_DETAIL)
                )
            )
        )

        assertNotNull(scheduledTasks.runIfDue(type, period))
        finish.complete(Unit)
    }

    @Test
    fun `the lease is released once the task finishes`() = runBlocking {
        val taskId = scheduledTasks.runIfDue(type, period)!!
        assertFalse(leases.tryAcquire("task:$type", "someone-else", Duration.ofMinutes(1)))

        finish.complete(Unit)
        withTimeout(2000) {
            while (tasksRepo.getTask(taskId)?.taskStatus?.status == Status.PENDING) delay(10)
        }
        withTimeout(2000) {
            while (!leases.tryAcquire("task:$type", "someone-else", Duration.ofMinutes(1))) delay(10)
        }
        assertEquals(Status.SUCCESSFUL, tasksRepo.getTask(taskId)?.taskStatus?.status)
    }
}
