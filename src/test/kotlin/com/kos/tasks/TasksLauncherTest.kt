package com.kos.tasks

import com.kos.tasks.TasksTestHelper.task
import com.kos.tasks.TasksTestHelper.taskWithType
import com.kos.tasks.repository.TasksRepository
import com.kos.tasks.runnables.CacheGameDataRunnable
import com.kos.tasks.runnables.ScheduledTaskRunnable
import com.kos.views.Game
import io.mockk.coEvery
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.time.OffsetDateTime
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class TasksLauncherTest {

    private val now = OffsetDateTime.now()
    private val period = 120

    @Test
    fun `a task that never ran starts right away`() {
        assertEquals(0, initialDelayMinutes(null, now, period))
    }

    @Test
    fun `a task waits what is left of its period since it last ran`() {
        assertEquals(90, initialDelayMinutes(task(now.minusMinutes(30)), now, period))
    }

    @Test
    fun `a task whose period has passed starts right away`() {
        assertEquals(0, initialDelayMinutes(task(now.minusMinutes(150)), now, period))
    }

    @Test
    fun `a failed task still waits for its period`() {
        val failed = task(now.minusMinutes(30)).copy(
            taskStatus = TaskStatus(Status.ERROR),
            error = TaskError(null, "boom")
        )
        assertEquals(90, initialDelayMinutes(failed, now, period))
    }

    @Test
    fun `a task interrupted by a shutdown starts right away`() {
        val interrupted = task(now.minusMinutes(30)).copy(
            taskStatus = TaskStatus(Status.WARNING),
            error = TaskError(null, INTERRUPTED_DETAIL)
        )
        assertEquals(0, initialDelayMinutes(interrupted, now, period))
    }

    private data class Scheduled(val runnable: Runnable, val initialDelay: Long, val period: Long)

    private val lastRunMinutesAgo = 10L

    private val expectedPeriods = mapOf(
        TaskType.TOKEN_CLEANUP_TASK to 15L,
        TaskType.CACHE_LOL_DATA_TASK to 30L,
        TaskType.CACHE_WOW_DATA_TASK to 120L,
        TaskType.CACHE_WOW_CLASSIC_DATA_TASK to 120L,
        TaskType.CACHE_WOW_FOREVER_DATA_TASK to 120L,
        TaskType.UPDATE_LOL_ENTITIES_TASK to 1440L,
        TaskType.UPDATE_WOW_GUILDS to 1440L,
        TaskType.UPDATE_WOW_CLASSIC_GUILDS to 1440L,
        TaskType.UPDATE_WOW_FOREVER_GUILDS to 1440L,
        TaskType.EVENT_CLEANUP_TASK to 4320L,
        TaskType.TASK_CLEANUP_TASK to 10080L
    )

    private fun launchTasks(): Map<TaskType, Scheduled> {
        val lastRun = OffsetDateTime.now().minusMinutes(lastRunMinutesAgo)
        val tasksRepository = mockk<TasksRepository>()
        coEvery { tasksRepository.getLastExecution(any()) } answers { taskWithType(lastRun, firstArg()) }
        val scheduled = mutableListOf<Scheduled>()
        val executorService = mockk<ScheduledExecutorService>()
        every { executorService.scheduleAtFixedRate(any(), any(), any(), TimeUnit.MINUTES) } answers {
            scheduled.add(Scheduled(firstArg(), secondArg(), thirdArg()))
            mockk()
        }
        every { executorService.shutdown() } just Runs

        runBlocking {
            TasksLauncher(
                mockk(), tasksRepository, executorService, mockk(), mockk(), CoroutineScope(Dispatchers.Unconfined)
            ).launchTasks()
        }

        return scheduled.associateBy { it.runnable.taskType() }.also {
            assertEquals(scheduled.size, it.size, "a task type was scheduled more than once")
        }
    }

    private fun Runnable.taskType(): TaskType = when (this) {
        is ScheduledTaskRunnable -> taskType
        is CacheGameDataRunnable -> task
        else -> error("unexpected runnable $this")
    }

    private fun Runnable.periodMinutes(): Long = when (this) {
        is ScheduledTaskRunnable -> periodMinutes.toLong()
        is CacheGameDataRunnable -> periodMinutes.toLong()
        else -> error("unexpected runnable $this")
    }

    @Test
    fun `every recurring task is scheduled once with its period`() {
        assertEquals(expectedPeriods, launchTasks().mapValues { it.value.period })
    }

    @Test
    fun `every task is told the same period it is scheduled with`() {
        launchTasks().forEach { (type, scheduled) ->
            assertEquals(scheduled.period, scheduled.runnable.periodMinutes(), "$type")
        }
    }

    @Test
    fun `every task waits what is left of its own period since it last ran`() {
        launchTasks().forEach { (type, scheduled) ->
            assertEquals(scheduled.period - lastRunMinutesAgo, scheduled.initialDelay, "$type")
        }
    }

    @Test
    fun `every cache data task clears the data of its own game`() {
        val games = launchTasks().values.map { it.runnable }.filterIsInstance<CacheGameDataRunnable>()
            .associate { it.task to it.game }

        assertEquals(
            mapOf(
                TaskType.CACHE_LOL_DATA_TASK to Game.LOL,
                TaskType.CACHE_WOW_DATA_TASK to Game.WOW,
                TaskType.CACHE_WOW_CLASSIC_DATA_TASK to Game.WOW_CLASSIC,
                TaskType.CACHE_WOW_FOREVER_DATA_TASK to Game.WOW_FOREVER
            ),
            games
        )
    }
}
