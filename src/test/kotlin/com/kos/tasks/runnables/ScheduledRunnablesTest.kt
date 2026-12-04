package com.kos.tasks.runnables

import com.kos.datacache.DataCacheService
import com.kos.tasks.ScheduledTasks
import com.kos.tasks.TaskType
import com.kos.views.Game
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test

class ScheduledRunnablesTest {

    private val scheduledTasks = mockk<ScheduledTasks>()
    private val dataCacheService = mockk<DataCacheService>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @Test
    fun `a scheduled task runs its task if due with its period`() {
        coEvery { scheduledTasks.runIfDue(TaskType.TOKEN_CLEANUP_TASK, 15) } returns "task-1"

        ScheduledTaskRunnable(scheduledTasks, TaskType.TOKEN_CLEANUP_TASK, 15, scope).run()

        coVerify(exactly = 1) { scheduledTasks.runIfDue(TaskType.TOKEN_CLEANUP_TASK, 15) }
    }

    @Test
    fun `a cache data task clears the expired data of its game when it runs`() {
        coEvery { scheduledTasks.runIfDue(TaskType.CACHE_WOW_DATA_TASK, 120) } returns "task-1"
        coEvery { dataCacheService.clearExpired(Game.WOW, false) } returns 3

        CacheGameDataRunnable(scheduledTasks, dataCacheService, scope, Game.WOW, TaskType.CACHE_WOW_DATA_TASK, 120).run()

        coVerify(exactly = 1) { dataCacheService.clearExpired(Game.WOW, false) }
    }

    @Test
    fun `a cache data task leaves the cache alone when it is not due`() {
        coEvery { scheduledTasks.runIfDue(TaskType.CACHE_LOL_DATA_TASK, 30) } returns null

        CacheGameDataRunnable(scheduledTasks, dataCacheService, scope, Game.LOL, TaskType.CACHE_LOL_DATA_TASK, 30).run()

        coVerify(exactly = 0) { dataCacheService.clearExpired(any(), any()) }
    }
}
