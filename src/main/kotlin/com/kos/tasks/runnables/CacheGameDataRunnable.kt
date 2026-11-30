package com.kos.tasks.runnables

import com.kos.common.WithLogger
import com.kos.datacache.DataCacheService
import com.kos.tasks.TaskType
import com.kos.tasks.ScheduledTasks
import com.kos.views.Game
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

data class CacheGameDataRunnable(
    val scheduledTasks: ScheduledTasks,
    val dataCacheService: DataCacheService,
    val coroutineScope: CoroutineScope,
    val game: Game,
    val task: TaskType,
    val periodMinutes: Int
) : Runnable, WithLogger("cacheGameDataTask") {

    override fun run() {
        coroutineScope.launch {
            val ranHere = scheduledTasks.runIfDue(task, periodMinutes) != null
            if (!ranHere) return@launch
            logger.info("Running filling cache data task")
            val deletedRecords = dataCacheService.clearExpired(game, false)
            val deletionMessage = "Deleted $deletedRecords cached records"
            logger.info(deletionMessage)
        }
    }
}