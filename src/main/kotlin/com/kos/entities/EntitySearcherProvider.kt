package com.kos.entities

import com.kos.views.Game

class EntitySearcherProvider(
    private val wowSearcher: EntitySearcher,
    private val wowForeverSearcher: EntitySearcher
) {
    fun searcherFor(game: Game): EntitySearcher? = when (game) {
        Game.WOW -> wowSearcher
        Game.WOW_FOREVER -> wowForeverSearcher
        Game.WOW_CLASSIC, Game.LOL -> null
    }
}
