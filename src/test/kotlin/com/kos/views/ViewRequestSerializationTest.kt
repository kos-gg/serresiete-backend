package com.kos.views

import com.kos.entities.domain.LolEntityRequest
import com.kos.entities.domain.entityRequestSerializersModule
import com.kos.entities.domain.withAlias
import com.kos.eventsourcing.events.EventData
import com.kos.eventsourcing.events.ViewToBeCreatedEvent
import com.kos.eventsourcing.events.repository.eventDataJson
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class ViewRequestSerializationTest {

    private val apiJson = Json {
        serializersModule = entityRequestSerializersModule
        classDiscriminator = "type"
    }

    @Test
    fun `a view request reads the alias next to the fields of each entity`() {
        assertEquals(
            ViewRequest(
                "view",
                true,
                listOf(LolEntityRequest("kako", "EUW").withAlias("Kako"), LolEntityRequest("sanxei", "EUW").withAlias(null)),
                Game.LOL,
                false
            ),
            apiJson.decodeFromString<ViewRequest>(
                """{"name":"view","published":true,"entities":[{"type":"lol","name":"kako","tag":"EUW","alias":"Kako"},{"type":"lol","name":"sanxei","tag":"EUW"}],"game":"LOL","featured":false}"""
            )
        )
    }

    @Test
    fun `a view to be created event stored with the alias inside each entity is still read`() {
        assertEquals(
            ViewToBeCreatedEvent(
                "1", "view", true, listOf(LolEntityRequest("kako", "EUW").withAlias("Kako")), Game.LOL, "owner", false, null
            ),
            eventDataJson.decodeFromString<EventData>(
                """{"type":"com.kos.eventsourcing.events.ViewToBeCreatedEvent","id":"1","name":"view","published":true,"entities":[{"type":"lol","name":"kako","tag":"EUW","alias":"Kako"}],"game":"LOL","owner":"owner","featured":false,"extraArguments":null}"""
            )
        )
    }

    @Test
    fun `a view to be created event keeps the alias inside each entity`() {
        assertEquals(
            """{"type":"com.kos.eventsourcing.events.ViewToBeCreatedEvent","id":"1","name":"view","published":true,"entities":[{"type":"lol","name":"kako","tag":"EUW","alias":"Kako"}],"game":"LOL","owner":"owner","featured":false,"extraArguments":null}""",
            eventDataJson.encodeToString<EventData>(
                ViewToBeCreatedEvent(
                    "1", "view", true, listOf(LolEntityRequest("kako", "EUW").withAlias("Kako")), Game.LOL, "owner", false, null
                )
            )
        )
    }
}
