package com.kos.sources.wowforever.itemlevels

import com.kos.common.WithState

data class WowForeverItemLevel(
    val id: Long,
    val level: Int
)

interface WowForeverItemLevelRepository : WithState<List<WowForeverItemLevel>, WowForeverItemLevelRepository> {
    suspend fun getLevels(ids: Set<Long>): Map<Long, Int>
    suspend fun insert(itemLevels: List<WowForeverItemLevel>)
}
