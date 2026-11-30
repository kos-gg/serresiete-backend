package com.kos.entities.sync

import com.kos.views.Game

class EntitySynchronizerProvider(
    private val wowSynchronizer: EntitySynchronizer,
    private val wowClassicSynchronizer: EntitySynchronizer,
    private val lolSynchronizer: EntitySynchronizer,
    private val wowForeverSynchronizer: EntitySynchronizer
) {
    fun synchronizerFor(game: Game): EntitySynchronizer = when (game) {
        Game.WOW -> wowSynchronizer
        Game.WOW_CLASSIC -> wowClassicSynchronizer
        Game.LOL -> lolSynchronizer
        Game.WOW_FOREVER -> wowForeverSynchronizer
    }
}
