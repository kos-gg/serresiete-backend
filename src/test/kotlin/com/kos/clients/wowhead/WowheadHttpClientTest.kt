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

    private val client = WowheadHttpClient(HttpClient(MockEngine { request ->
        when (request.url.toString()) {
            "https://nether.wowhead.com/forever/tooltip/item/10410" ->
                respond(leggingsOfTheFang, HttpStatusCode.OK)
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
}
