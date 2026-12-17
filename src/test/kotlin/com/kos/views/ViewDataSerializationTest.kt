package com.kos.views

import com.kos.datacache.domain.LolData
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.entityRequestSerializersModule
import com.kos.entities.domain.withAlias
import com.kos.entities.groups.WowForeverGuild
import com.kos.entities.groups.WowGuild
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class ViewDataSerializationTest {

    private val json = Json {
        serializersModule = entityRequestSerializersModule
        classDiscriminator = "type"
    }

    private val lolData = LolData(1389, 499, "kako", "EUW", mapOf())

    @Test
    fun `view data items keep their type and carry the alias of the entity`() {
        assertEquals(
            """{"viewName":"view","group":null,"data":[{"type":"lol","summonerIcon":1389,"summonerLevel":499,"summonerName":"kako","summonerTag":"EUW","leagues":{},"alias":"Kako"}]}""",
            json.encodeToString(ViewData("view", null, listOf(lolData.withAlias("Kako"))))
        )
    }

    @Test
    fun `view data items without alias carry a null alias`() {
        assertEquals(
            """{"viewName":"view","group":null,"data":[{"type":"lol","summonerIcon":1389,"summonerLevel":499,"summonerName":"kako","summonerTag":"EUW","leagues":{},"alias":null}]}""",
            json.encodeToString(ViewData("view", null, listOf(lolData.withAlias(null))))
        )
    }

    @Test
    fun `view data of a guild view carries what is needed to join it`() {
        assertEquals(
            """{"viewName":"view","group":{"type":"wow","name":"method","realm":"twisting-nether","region":"eu","blizzardId":1},"data":[]}""",
            json.encodeToString(ViewData("view", WowGuild("method", "twisting-nether", "eu", 1), listOf()))
        )
        assertEquals(
            """{"viewName":"view","group":{"type":"wow","name":"method","realm":"nightslayer","region":"eu","blizzardId":1,"mode":"ERA"},"data":[]}""",
            json.encodeToString(ViewData("view", WowGuild("method", "nightslayer", "eu", 1, WowClassicMode.ERA), listOf()))
        )
        assertEquals(
            """{"viewName":"view","group":{"type":"wow_forever","name":"tsalab","region":"eu","blizzardId":1},"data":[]}""",
            json.encodeToString(ViewData("view", WowForeverGuild("tsalab", "eu", 1), listOf()))
        )
    }

    @Test
    fun `view data of a wow classic view says which mode it is of`() {
        assertEquals(
            """{"viewName":"view","group":null,"data":[],"extraArguments":{"type":"wow_classic","mode":"ERA_HARDCORE"}}""",
            json.encodeToString(ViewData("view", null, listOf(), WowClassicExtraArguments(WowClassicMode.ERA_HARDCORE)))
        )
    }
}
