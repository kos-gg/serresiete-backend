package com.kos.sources.wowforever.itemlevels

import com.kos.common.InMemoryRepository

class WowForeverItemLevelInMemoryRepository : WowForeverItemLevelRepository, InMemoryRepository {

    private val itemLevels: MutableMap<Long, WowForeverItemLevel> = mutableMapOf()

    override suspend fun getLevels(ids: Set<Long>): Map<Long, Int> =
        itemLevels.values
            .filter { it.id in ids }
            .associate { it.id to it.level }

    override suspend fun insert(itemLevels: List<WowForeverItemLevel>) {
        itemLevels.forEach { this.itemLevels.putIfAbsent(it.id, it) }
    }

    override suspend fun state(): List<WowForeverItemLevel> =
        itemLevels.values.sortedBy { it.id }

    override suspend fun withState(initialState: List<WowForeverItemLevel>): WowForeverItemLevelRepository {
        insert(initialState)
        return this
    }

    override fun clear() {
        itemLevels.clear()
    }
}
