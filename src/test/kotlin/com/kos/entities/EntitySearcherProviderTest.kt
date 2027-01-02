package com.kos.entities

import com.kos.views.Game
import org.mockito.Mockito.mock
import kotlin.test.Test
import kotlin.test.assertEquals

class EntitySearcherProviderTest {
    private val wowSearcher = mock(EntitySearcher::class.java)
    private val wowForeverSearcher = mock(EntitySearcher::class.java)
    private val provider = EntitySearcherProvider(wowSearcher, wowForeverSearcher)

    @Test
    fun `each game has its own searcher, and some have none`() {
        assertEquals(wowSearcher, provider.searcherFor(Game.WOW))
        assertEquals(wowForeverSearcher, provider.searcherFor(Game.WOW_FOREVER))
        assertEquals(null, provider.searcherFor(Game.WOW_CLASSIC))
        assertEquals(null, provider.searcherFor(Game.LOL))
    }
}
