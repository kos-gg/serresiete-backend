package com.kos.clients.wowhead

import arrow.core.Either
import com.kos.clients.JsonParseError
import com.kos.clients.NotFound
import com.kos.clients.config.RetryConfig
import com.kos.clients.config.wowheadHttpClientConfig
import io.ktor.client.*
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WowheadHttpClientTest {

    private val leggingsOfTheFang =
        """{"name":"Leggings of the Fang","quality":3,"icon":"inv_pants_11","tooltip":"<table><tr><td><!--nstart--><b class=\"q3\">Leggings of the Fang</b><!--nend--><span class=\"q\"><br>Item Level <!--ilvl-->22</span><!--bo--><br>Binds when picked up</td></tr></table>"}"""

    private val shoulderPadsXml =
        """<?xml version="1.0" encoding="UTF-8"?><wowhead><item id="7352"><name><![CDATA[Earthen Leather Shoulders]]></name><level>20</level><quality id="2">Uncommon</quality><class id="4"><![CDATA[Armor]]></class><subclass id="2"><![CDATA[Leather Armor]]></subclass><icon displayId="4593">inv_shoulder_06</icon><inventorySlot id="3">Shoulder</inventorySlot><htmlTooltip><![CDATA[<table></table>]]></htmlTooltip></item></wowhead>"""

    private val client = WowheadHttpClient(HttpClient(MockEngine { request ->
        when (request.url.toString()) {
            "https://nether.wowhead.com/forever/tooltip/item/10410" ->
                respond(leggingsOfTheFang, HttpStatusCode.OK)
            "https://www.wowhead.com/classic/item=7352&xml" -> respond(shoulderPadsXml, HttpStatusCode.OK)
            "https://www.wowhead.com/tbc/item=99999999&xml" ->
                respond("""<?xml version="1.0" encoding="UTF-8"?><wowhead><error>Item not found!</error></wowhead>""", HttpStatusCode.OK)
            "https://nether.wowhead.com/forever/tooltip/item/1" ->
                respond("""{"name":"No level","tooltip":"<table></table>"}""", HttpStatusCode.OK)
            else -> respond("""{"error":"Item not found"}""", HttpStatusCode.NotFound)
        }
    }) { wowheadHttpClientConfig(RetryConfig(0, 0)) })

    @Test
    fun `getForeverItemLevel reads the item level from the forever tooltip`() = runBlocking {
        assertEquals(Either.Right(22), client.getForeverItemLevel(10410))
    }

    @Test
    fun `getForeverItemLevel returns not found when wowhead doesn't know the item`() = runBlocking {
        assertEquals(Either.Left(NotFound), client.getForeverItemLevel(999999))
    }

    @Test
    fun `getForeverItemLevel fails when the tooltip has no item level`() = runBlocking {
        assertTrue(client.getForeverItemLevel(1).isLeft { it is JsonParseError })
    }

    @Test
    fun `getItemDisplay reads the display id and the inventory type from the item xml of the environment`() = runBlocking {
        assertEquals(Either.Right(WowheadItemDisplay(4593, 3)), client.getItemDisplay("classic", 7352))
    }

    @Test
    fun `getItemDisplay fails when wowhead doesn't know the item`() = runBlocking {
        assertTrue(client.getItemDisplay("tbc", 99999999).isLeft { it is JsonParseError })
    }
}
