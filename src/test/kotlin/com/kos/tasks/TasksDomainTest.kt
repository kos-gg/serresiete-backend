package com.kos.tasks

import kotlin.test.Test
import kotlin.test.assertEquals

class TasksDomainTest {

    @Test
    fun `entries to string should return a list of my task types as strings`() {
        val expected = listOf(
            "cacheWowDataTask",
            "cacheWowClassicDataTask",
            "cacheWowForeverDataTask",
            "cacheLolDataTask",
            "tokenCleanupTask",
            "taskCleanupTask",
            "updateLolEntitiesTask",
            "cacheClearTask",
            "updateWowClassicGuilds",
            "updateMythicPlusSeason",
            "cacheGameViewDataTask",
            "updateWowGuilds",
            "updateWowForeverGuilds",
            "eventCleanupTask"
        )
        assertEquals(expected, TaskType.entries.map { it.toString() })
    }
}