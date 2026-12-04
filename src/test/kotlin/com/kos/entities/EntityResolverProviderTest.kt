package com.kos.entities

import com.kos.entities.groups.GroupResolver
import com.kos.views.Game
import org.mockito.Mockito.mock
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class EntityResolverProviderTest {
    private val wowResolver = mock(EntityResolver::class.java)
    private val wowGuildResolver = mock(GroupResolver::class.java)
    private val wowClassicResolver = mock(EntityResolver::class.java)
    private val wowClassicGuildResolver = mock(GroupResolver::class.java)
    private val lolResolver = mock(EntityResolver::class.java)
    private val wowForeverResolver = mock(EntityResolver::class.java)
    private val wowForeverGuildResolver = mock(GroupResolver::class.java)
    private val provider = EntityResolverProvider(
        wowResolver = wowResolver,
        wowGuildResolver = wowGuildResolver,
        wowClassicResolver = wowClassicResolver,
        wowClassicGuildResolver = wowClassicGuildResolver,
        lolResolver = lolResolver,
        wowForeverResolver = wowForeverResolver,
        wowForeverGuildResolver = wowForeverGuildResolver
    )

    @Test
    fun `guilds are resolved by the guild resolver of their game`() {
        assertSame(wowGuildResolver, provider.guildResolverFor(Game.WOW))
        assertSame(wowClassicGuildResolver, provider.guildResolverFor(Game.WOW_CLASSIC))
        assertSame(wowForeverGuildResolver, provider.guildResolverFor(Game.WOW_FOREVER))
    }

    @Test
    fun `lol has no guild resolver`() {
        assertFailsWith<IllegalStateException> { provider.guildResolverFor(Game.LOL) }
    }

    @Test
    fun `characters are resolved by the entity resolver of their game`() {
        assertSame(wowResolver, provider.resolverFor(Game.WOW))
        assertSame(wowClassicResolver, provider.resolverFor(Game.WOW_CLASSIC))
        assertSame(lolResolver, provider.resolverFor(Game.LOL))
        assertSame(wowForeverResolver, provider.resolverFor(Game.WOW_FOREVER))
    }
}
