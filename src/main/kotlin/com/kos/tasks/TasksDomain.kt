package com.kos.tasks

import arrow.core.Either
import com.kos.common.OffsetDateTimeSerializer
import com.kos.common.error.InvalidTaskType
import kotlinx.serialization.Serializable
import java.time.OffsetDateTime

@Serializable
data class Task(
    val id: String,
    val type: TaskType,
    val taskStatus: TaskStatus,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val inserted: OffsetDateTime,
    val error: TaskError? = null
)

@Serializable
data class TaskStatus(
    val status: Status,
    @Serializable(with = OffsetDateTimeSerializer::class)
    val retryAfter: OffsetDateTime? = null
)

@Serializable
data class TaskError(
    val arguments: Map<String, String>?,
    val detail: String
)

const val INTERRUPTED_DETAIL = "Interrupted: the instance shut down before the task finished"

fun Task.wasInterrupted(): Boolean = error?.detail == INTERRUPTED_DETAIL

data class TaskCompleted(val retryAfter: OffsetDateTime? = null)

data class TaskFailed(val detail: String, val retryAfter: OffsetDateTime? = null, val isWarning: Boolean = false)

@Serializable
enum class Status {
    PENDING {
        override fun toString(): String = "pending"
    },
    SUCCESSFUL {
        override fun toString(): String = "successful"
    },
    ERROR {
        override fun toString(): String = "error"
    },
    WARNING {
        override fun toString(): String = "warning"
    };

    companion object {
        fun fromString(value: String): Either<IllegalArgumentException, Status> = when (value) {
            "pending" -> Either.Right(PENDING)
            "successful" -> Either.Right(SUCCESSFUL)
            "error" -> Either.Right(ERROR)
            "warning" -> Either.Right(WARNING)
            else -> Either.Left(IllegalArgumentException("Unknown status: $value"))
        }
    }
}

@Serializable
enum class TaskType {
    CACHE_WOW_DATA_TASK {
        override fun toString(): String = "cacheWowDataTask"
    },
    CACHE_WOW_CLASSIC_DATA_TASK {
        override fun toString(): String = "cacheWowClassicDataTask"
    },
    CACHE_WOW_FOREVER_DATA_TASK {
        override fun toString(): String = "cacheWowForeverDataTask"
    },
    CACHE_LOL_DATA_TASK {
        override fun toString(): String = "cacheLolDataTask"
    },
    TOKEN_CLEANUP_TASK {
        override fun toString(): String = "tokenCleanupTask"
    },
    TASK_CLEANUP_TASK {
        override fun toString(): String = "taskCleanupTask"
    },
    UPDATE_LOL_ENTITIES_TASK {
        override fun toString(): String = "updateLolEntitiesTask"
    },
    CACHE_CLEAR_TASK {
        override fun toString(): String = "cacheClearTask"
    },
    UPDATE_WOW_CLASSIC_GUILDS {
        override fun toString(): String = "updateWowClassicGuilds"
    },
    UPDATE_MYTHIC_PLUS_SEASON {
        override fun toString(): String = "updateMythicPlusSeason"
    },
    CACHE_GAME_VIEW_DATA_TASK {
        override fun toString(): String = "cacheGameViewDataTask"
    },
    UPDATE_WOW_GUILDS {
        override fun toString(): String = "updateWowGuilds"
    },
    UPDATE_WOW_FOREVER_GUILDS {
        override fun toString(): String = "updateWowForeverGuilds"
    },
    EVENT_CLEANUP_TASK {
        override fun toString(): String = "eventCleanupTask"
    };

    companion object {
        fun fromString(value: String): Either<InvalidTaskType, TaskType> = when (value) {
            "cacheWowDataTask" -> Either.Right(CACHE_WOW_DATA_TASK)
            "cacheWowClassicDataTask" -> Either.Right(CACHE_WOW_CLASSIC_DATA_TASK)
            "cacheWowForeverDataTask" -> Either.Right(CACHE_WOW_FOREVER_DATA_TASK)
            "cacheLolDataTask" -> Either.Right(CACHE_LOL_DATA_TASK)
            "tokenCleanupTask" -> Either.Right(TOKEN_CLEANUP_TASK)
            "taskCleanupTask" -> Either.Right(TASK_CLEANUP_TASK)
            "updateLolEntitiesTask" -> Either.Right(UPDATE_LOL_ENTITIES_TASK)
            "cacheClearTask" -> Either.Right(CACHE_CLEAR_TASK)
            "updateWowClassicGuilds" -> Either.Right(UPDATE_WOW_CLASSIC_GUILDS)
            "updateMythicPlusSeason" -> Either.Right(UPDATE_MYTHIC_PLUS_SEASON)
            "cacheGameViewDataTask" -> Either.Right(CACHE_GAME_VIEW_DATA_TASK)
            "updateWowGuilds" -> Either.Right(UPDATE_WOW_GUILDS)
            "updateWowForeverGuilds" -> Either.Right(UPDATE_WOW_FOREVER_GUILDS)
            "eventCleanupTask" -> Either.Right(EVENT_CLEANUP_TASK)
            else -> Either.Left(InvalidTaskType(value))
        }
    }
}

@Serializable
data class TaskRequest(val type: TaskType, val arguments: Map<String, String>? = null)

data class GetTasksQuery(
    val type: TaskType?,
    val statuses: Set<Status>?,
    val page: Int?,
    val limit: Int?,
    val includeMetadata: Boolean
)

@Serializable
data class TasksMetadata(val totalCount: Int)

@Serializable
data class GetTasksResponse(val metadata: TasksMetadata? = null, val records: List<Task>)
