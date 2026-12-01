package com.kos.views

import com.kos.datacache.domain.LolData
import com.kos.entities.domain.entityRequestSerializersModule
import com.kos.entities.domain.withAlias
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
            """{"viewName":"view","data":[{"type":"lol","summonerIcon":1389,"summonerLevel":499,"summonerName":"kako","summonerTag":"EUW","leagues":{},"alias":"Kako"}]}""",
            json.encodeToString(ViewData("view", listOf(lolData.withAlias("Kako"))))
        )
    }

    @Test
    fun `view data items without alias carry a null alias`() {
        assertEquals(
            """{"viewName":"view","data":[{"type":"lol","summonerIcon":1389,"summonerLevel":499,"summonerName":"kako","summonerTag":"EUW","leagues":{},"alias":null}]}""",
            json.encodeToString(ViewData("view", listOf(lolData.withAlias(null))))
        )
    }
}
