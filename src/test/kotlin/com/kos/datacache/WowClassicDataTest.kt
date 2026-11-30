package com.kos.datacache

import com.kos.datacache.TestHelper.wowClassicData
import com.kos.datacache.domain.Data
import com.kos.datacache.domain.WowClassicData
import kotlinx.serialization.json.*
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import kotlin.test.Test

class WowClassicDataTest {
    private val json = Json { encodeDefaults = false }

    @Test
    fun `wow classic data keeps its json when read and written again`() {
        val data = json.decodeFromString<Data>(wowClassicData)

        assertInstanceOf(WowClassicData::class.java, data)
        assertEquals(
            json.parseToJsonElement(wowClassicData).withNumbersAsDoubles(),
            json.encodeToJsonElement(Data.serializer(), data).withNumbersAsDoubles()
        )
    }

    private fun JsonElement.withNumbersAsDoubles(): JsonElement = when (this) {
        is JsonObject -> JsonObject(mapValues { it.value.withNumbersAsDoubles() })
        is JsonArray -> JsonArray(map { it.withNumbersAsDoubles() })
        is JsonNull -> this
        is JsonPrimitive -> if (isString) this else doubleOrNull?.let(::JsonPrimitive) ?: this
    }
}
