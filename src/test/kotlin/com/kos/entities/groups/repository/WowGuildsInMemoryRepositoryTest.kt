package com.kos.entities.groups.repository

import com.kos.views.Game
import org.junit.jupiter.api.BeforeEach
import java.util.*

class WowGuildsInMemoryRepositoryTest : GroupsRepositoryTest() {
    override val repository = WowGuildsInMemoryRepository()

    @BeforeEach
    fun beforeEach() {
        repository.clear()
    }

    override suspend fun createView(owner: String, game: Game): String = UUID.randomUUID().toString()
}
