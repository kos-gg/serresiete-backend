package com.kos.tasks.runners

import arrow.core.Either
import arrow.core.raise.either
import arrow.core.raise.ensure
import com.kos.common.WithLogger
import com.kos.entities.groups.GroupsService
import com.kos.tasks.TaskCompleted
import com.kos.tasks.TaskFailed
import com.kos.tasks.TaskType
import com.kos.views.Game

class UpdateWowClassicGuildsTaskRunner(
    private val groupsService: GroupsService
) : TaskRunner, WithLogger("updateWowClassicGuildsTaskRunner") {

    override val type = TaskType.UPDATE_WOW_CLASSIC_GUILDS

    override suspend fun run(arguments: Map<String, String>?): Either<TaskFailed, TaskCompleted> = either {
        logger.info("Updating wow classic guild entities")
        val errors = groupsService.update(Game.WOW_CLASSIC)
        ensure(errors.isEmpty()) { TaskFailed(errors.joinToString(",\n") { it.error() }, isWarning = true) }
        TaskCompleted()
    }
}
