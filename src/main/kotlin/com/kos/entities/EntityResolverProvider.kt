package com.kos.entities

import com.kos.entities.groups.GroupResolver
import com.kos.views.Game

class EntityResolverProvider(
    private val wowResolver: EntityResolver,
    private val wowGuildResolver: GroupResolver<*, *>,
    private val wowClassicResolver: EntityResolver,
    private val wowClassicGuildResolver: GroupResolver<*, *>,
    private val lolResolver: EntityResolver,
    private val wowForeverResolver: EntityResolver,
    private val wowForeverGuildResolver: GroupResolver<*, *>
) {
    fun resolverFor(game: Game): EntityResolver = when (game) {
        Game.WOW -> wowResolver
        Game.WOW_CLASSIC -> wowClassicResolver
        Game.LOL -> lolResolver
        Game.WOW_FOREVER -> wowForeverResolver
    }

    fun guildResolverFor(game: Game): GroupResolver<*, *> = when (game) {
        Game.WOW -> wowGuildResolver
        Game.WOW_CLASSIC -> wowClassicGuildResolver
        Game.WOW_FOREVER -> wowForeverGuildResolver
        Game.LOL -> error("$game has no guilds")
    }
}
