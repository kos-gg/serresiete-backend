package com.kos.entities

import com.kos.views.Game

class EntityResolverProvider(
    private val wowResolver: EntityResolver,
    private val wowClassicResolver: EntityResolver,
    private val lolResolver: EntityResolver,
    private val wowForeverResolver: EntityResolver
) {
    fun resolverFor(game: Game): EntityResolver = when (game) {
        Game.WOW -> wowResolver
        Game.WOW_CLASSIC -> wowClassicResolver
        Game.LOL -> lolResolver
        Game.WOW_FOREVER -> wowForeverResolver
    }
}
