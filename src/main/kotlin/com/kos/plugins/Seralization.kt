package com.kos.plugins

import com.kos.entities.domain.entityRequestSerializersModule
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.plugins.contentnegotiation.*
import kotlinx.serialization.json.Json


fun Application.configureSerialization() {
    install(ContentNegotiation) {
        json(
            json = Json {
                serializersModule = entityRequestSerializersModule
                classDiscriminator = "type"
            }
        )
    }
}