package com.kos.tasks

import com.kos.auth.AuthService
import com.kos.common.WithLogger
import com.kos.datacache.DataCacheService
import com.kos.tasks.repository.TasksRepository
import com.kos.tasks.runnables.CacheGameDataRunnable
import com.kos.tasks.runnables.ScheduledTaskRunnable
import com.kos.views.Game
import kotlinx.coroutines.CoroutineScope
import java.time.Duration
import java.time.OffsetDateTime
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

data class TasksLauncher(
    private val scheduledTasks: ScheduledTasks,
    private val tasksRepository: TasksRepository,
    private val executorService: ScheduledExecutorService,
    private val authService: AuthService,
    private val dataCacheService: DataCacheService,
    private val coroutineScope: CoroutineScope
) : WithLogger("tasksLauncher") {
    suspend fun launchTasks() {
        val now = OffsetDateTime.now()
        val thirtyMinutesDelay = 30
        val twoHoursDelay = 120
        val fifteenMinutesDelay = 15
        val oneWeekDelay = 10080
        val oneDayDelay = 1440
        val threeDaysDelay = oneDayDelay * 3

        suspend fun getTaskInitialDelay(now: OffsetDateTime, taskType: TaskType, timeDelay: Int): Long =
            initialDelayMinutes(tasksRepository.getLastExecution(taskType), now, timeDelay)

        val cacheWowDataTaskInitDelay: Long = getTaskInitialDelay(now, TaskType.CACHE_WOW_DATA_TASK, twoHoursDelay)
        val cacheWowHcDataTaskInitDelay: Long =
            getTaskInitialDelay(now, TaskType.CACHE_WOW_HC_DATA_TASK, twoHoursDelay)
        val cacheWowForeverDataTaskInitDelay: Long =
            getTaskInitialDelay(now, TaskType.CACHE_WOW_FOREVER_DATA_TASK, twoHoursDelay)
        val cacheLolDataTaskInitDelay: Long = getTaskInitialDelay(now, TaskType.CACHE_LOL_DATA_TASK, thirtyMinutesDelay)
        val tokenCleanupInitDelay: Long = getTaskInitialDelay(now, TaskType.TOKEN_CLEANUP_TASK, fifteenMinutesDelay)
        val tasksCleanupInitDelay: Long = getTaskInitialDelay(now, TaskType.TASK_CLEANUP_TASK, oneWeekDelay)
        val updateLolEntitiesInitDelay: Long = getTaskInitialDelay(now, TaskType.UPDATE_LOL_ENTITIES_TASK, oneWeekDelay)
        val updateWowGuildsInitDelay: Long = getTaskInitialDelay(now, TaskType.UPDATE_WOW_HARDCORE_GUILDS, oneDayDelay)
        val updateWowRetailGuildsInitDelay: Long = getTaskInitialDelay(now, TaskType.UPDATE_WOW_GUILDS, oneDayDelay)
        val updateWowForeverGuildsInitDelay: Long =
            getTaskInitialDelay(now, TaskType.UPDATE_WOW_FOREVER_GUILDS, oneDayDelay)
        val eventCleanupInitDelay: Long = getTaskInitialDelay(now, TaskType.EVENT_CLEANUP_TASK, threeDaysDelay)

        logger.info("Setting $cacheWowDataTaskInitDelay minutes of delay before launching ${TaskType.CACHE_WOW_DATA_TASK}")
        logger.info("Setting $cacheLolDataTaskInitDelay minutes of delay before launching ${TaskType.CACHE_LOL_DATA_TASK}")
        logger.info("Setting $cacheWowHcDataTaskInitDelay minutes of delay before launching ${TaskType.CACHE_WOW_HC_DATA_TASK}")
        logger.info("Setting $cacheWowForeverDataTaskInitDelay minutes of delay before launching ${TaskType.CACHE_WOW_FOREVER_DATA_TASK}")
        logger.info("Setting $tokenCleanupInitDelay minutes of delay before launching ${TaskType.TOKEN_CLEANUP_TASK}")
        logger.info("Setting $tasksCleanupInitDelay minutes of delay before launching ${TaskType.TASK_CLEANUP_TASK}")
        logger.info("Setting $updateLolEntitiesInitDelay minutes of delay before launching ${TaskType.UPDATE_LOL_ENTITIES_TASK}")
        logger.info("Setting $updateWowGuildsInitDelay minutes of delay before launching ${TaskType.UPDATE_WOW_HARDCORE_GUILDS}")
        logger.info("Setting $updateWowRetailGuildsInitDelay minutes of delay before launching ${TaskType.UPDATE_WOW_GUILDS}")
        logger.info("Setting $updateWowForeverGuildsInitDelay minutes of delay before launching ${TaskType.UPDATE_WOW_FOREVER_GUILDS}")
        logger.info("Setting $eventCleanupInitDelay minutes of delay before launching ${TaskType.EVENT_CLEANUP_TASK}")

        executorService.scheduleAtFixedRate(
            ScheduledTaskRunnable(scheduledTasks, TaskType.TOKEN_CLEANUP_TASK, fifteenMinutesDelay, coroutineScope),
            tokenCleanupInitDelay, fifteenMinutesDelay.toLong(), TimeUnit.MINUTES
        )

        executorService.scheduleAtFixedRate(
            CacheGameDataRunnable(
                scheduledTasks,
                dataCacheService,
                coroutineScope,
                Game.LOL,
                TaskType.CACHE_LOL_DATA_TASK,
                thirtyMinutesDelay
            ),
            cacheLolDataTaskInitDelay, thirtyMinutesDelay.toLong(), TimeUnit.MINUTES
        )

        executorService.scheduleAtFixedRate(
            CacheGameDataRunnable(
                scheduledTasks,
                dataCacheService,
                coroutineScope,
                Game.WOW,
                TaskType.CACHE_WOW_DATA_TASK,
                twoHoursDelay
            ),
            cacheWowDataTaskInitDelay, twoHoursDelay.toLong(), TimeUnit.MINUTES
        )

        executorService.scheduleAtFixedRate(
            CacheGameDataRunnable(
                scheduledTasks,
                dataCacheService,
                coroutineScope,
                Game.WOW_HC,
                TaskType.CACHE_WOW_HC_DATA_TASK,
                twoHoursDelay
            ),
            cacheWowHcDataTaskInitDelay, twoHoursDelay.toLong(), TimeUnit.MINUTES
        )

        executorService.scheduleAtFixedRate(
            CacheGameDataRunnable(
                scheduledTasks,
                dataCacheService,
                coroutineScope,
                Game.WOW_FOREVER,
                TaskType.CACHE_WOW_FOREVER_DATA_TASK,
                twoHoursDelay
            ),
            cacheWowForeverDataTaskInitDelay, twoHoursDelay.toLong(), TimeUnit.MINUTES
        )

        executorService.scheduleAtFixedRate(
            ScheduledTaskRunnable(scheduledTasks, TaskType.TASK_CLEANUP_TASK, oneWeekDelay, coroutineScope),
            tasksCleanupInitDelay, oneWeekDelay.toLong(), TimeUnit.MINUTES
        )

        executorService.scheduleAtFixedRate(
            ScheduledTaskRunnable(scheduledTasks, TaskType.UPDATE_LOL_ENTITIES_TASK, oneDayDelay, coroutineScope),
            updateLolEntitiesInitDelay, oneDayDelay.toLong(), TimeUnit.MINUTES
        )

        executorService.scheduleAtFixedRate(
            ScheduledTaskRunnable(scheduledTasks, TaskType.UPDATE_WOW_HARDCORE_GUILDS, oneDayDelay, coroutineScope),
            updateWowGuildsInitDelay, oneDayDelay.toLong(), TimeUnit.MINUTES
        )

        executorService.scheduleAtFixedRate(
            ScheduledTaskRunnable(scheduledTasks, TaskType.UPDATE_WOW_GUILDS, oneDayDelay, coroutineScope),
            updateWowRetailGuildsInitDelay, oneDayDelay.toLong(), TimeUnit.MINUTES
        )

        executorService.scheduleAtFixedRate(
            ScheduledTaskRunnable(scheduledTasks, TaskType.UPDATE_WOW_FOREVER_GUILDS, oneDayDelay, coroutineScope),
            updateWowForeverGuildsInitDelay, oneDayDelay.toLong(), TimeUnit.MINUTES
        )

        executorService.scheduleAtFixedRate(
            ScheduledTaskRunnable(scheduledTasks, TaskType.EVENT_CLEANUP_TASK, threeDaysDelay, coroutineScope),
            eventCleanupInitDelay, threeDaysDelay.toLong(), TimeUnit.MINUTES
        )

        Runtime.getRuntime().addShutdownHook(Thread {
            executorService.shutdown()
        })
    }
}

// A task cut short by a shutdown didn't do its job, so it doesn't delay the next run.
internal fun initialDelayMinutes(lastExecution: Task?, now: OffsetDateTime, periodMinutes: Int): Long =
    lastExecution?.takeUnless { it.wasInterrupted() }?.inserted?.let {
        val differenceBetweenNowAndLastExecutionTime = Duration.between(it, now).toMinutes()
        if (differenceBetweenNowAndLastExecutionTime >= periodMinutes) 0
        else periodMinutes - differenceBetweenNowAndLastExecutionTime
    } ?: 0
