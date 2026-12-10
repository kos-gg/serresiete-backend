package com.kos.entities

import com.kos.views.Game
import org.mockito.Mockito.mock
import kotlin.test.Test
import kotlin.test.assertSame

class EntityResolverProviderTest {
    private val wowResolver = mock(EntityResolver::class.java)
    private val wowClassicResolver = mock(EntityResolver::class.java)
    private val lolResolver = mock(EntityResolver::class.java)
    private val wowForeverResolver = mock(EntityResolver::class.java)
    private val provider = EntityResolverProvider(
        wowResolver = wowResolver,
        wowClassicResolver = wowClassicResolver,
        lolResolver = lolResolver,
        wowForeverResolver = wowForeverResolver
    )

    @Test
    fun `characters are resolved by the entity resolver of their game`() {
        assertSame(wowResolver, provider.resolverFor(Game.WOW))
        assertSame(wowClassicResolver, provider.resolverFor(Game.WOW_CLASSIC))
        assertSame(lolResolver, provider.resolverFor(Game.LOL))
        assertSame(wowForeverResolver, provider.resolverFor(Game.WOW_FOREVER))
    }
}
