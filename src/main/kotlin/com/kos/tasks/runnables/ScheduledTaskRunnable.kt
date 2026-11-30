package com.kos.tasks.runnables

import com.kos.tasks.ScheduledTasks
import com.kos.tasks.TaskType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

data class ScheduledTaskRunnable(
    val scheduledTasks: ScheduledTasks,
    val taskType: TaskType,
    val periodMinutes: Int,
    val coroutineScope: CoroutineScope
) : Runnable {
    override fun run() {
        coroutineScope.launch { scheduledTasks.runIfDue(taskType, periodMinutes) }
    }
}
