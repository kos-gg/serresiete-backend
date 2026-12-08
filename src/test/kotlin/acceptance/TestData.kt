package acceptance

import com.kos.entities.domain.EntityRequest
import com.kos.entities.domain.LolEntityRequest
import com.kos.entities.domain.WowClassicMode
import com.kos.entities.domain.WowEntityRequest
import com.kos.entities.domain.WowForeverEntityRequest
import com.kos.views.Game
import com.kos.views.ViewExtraArguments
import com.kos.views.WowClassicExtraArguments
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

fun String.toGame(): Game = Game.valueOf(uppercase())

val acceptanceClassicMode = WowClassicMode.ERA_HARDCORE

const val mockedClassicCharacterId = 30758927L

const val wowForeverItemWithoutLevel = 15487L
const val wowheadForeverItemLevel = 16

fun wowEntityRequest(name: String, realm: String, region: String): WowEntityRequest =
    WowEntityRequest(name, region, realm)

fun wowClassicEntityRequest(
    name: String,
    realm: String,
    region: String,
    mode: WowClassicMode = acceptanceClassicMode
): WowEntityRequest = WowEntityRequest(name, region, realm, mode = mode)

fun storedWowEntityRequest(game: Game, name: String, realm: String, region: String): WowEntityRequest =
    when (game) {
        Game.WOW -> WowEntityRequest(name, region, realm, 1L)
        Game.WOW_CLASSIC -> wowClassicEntityRequest(name, realm, region).copy(blizzardId = mockedClassicCharacterId)
        else -> wowEntityRequest(name, realm, region)
    }

fun Game.viewExtraArguments(): ViewExtraArguments? = when (this) {
    Game.WOW_CLASSIC -> WowClassicExtraArguments(acceptanceClassicMode)
    Game.WOW, Game.LOL, Game.WOW_FOREVER -> null
}

fun Game.viewExtraArgumentsJson(): JsonObject? = when (this) {
    Game.WOW_CLASSIC -> buildJsonObject {
        put("type", "wow_classic")
        put("mode", acceptanceClassicMode.name)
    }

    Game.WOW, Game.LOL, Game.WOW_FOREVER -> null
}

fun wowForeverEntityRequest(name: String, surname: String, region: String): WowForeverEntityRequest =
    WowForeverEntityRequest(name, surname, region)

fun existingEntityRow(game: Game): Map<String, String> = when (game) {
    Game.WOW, Game.WOW_CLASSIC -> mapOf("name" to "Sanxei", "region" to "eu", "realm" to "Silvermoon")
    Game.LOL -> mapOf("name" to "GTP ZeroMVPs", "tag" to "EUW")
    Game.WOW_FOREVER -> mapOf("name" to "Sanxei", "surname" to "Tarde", "region" to "eu")
}

fun newEntityRow(game: Game): Map<String, String> = when (game) {
    Game.WOW, Game.WOW_CLASSIC -> mapOf("name" to "Threndil", "region" to "eu", "realm" to "Silvermoon")
    Game.LOL -> mapOf("name" to "Faker", "tag" to "T1")
    Game.WOW_FOREVER -> mapOf("name" to "Threndil", "surname" to "Pronto", "region" to "eu")
}

fun Game.entityRequest(row: Map<String, String>): EntityRequest = when (this) {
    Game.WOW -> WowEntityRequest(row.getValue("name"), row.getValue("region"), row.getValue("realm"))
    Game.WOW_CLASSIC -> wowClassicEntityRequest(row.getValue("name"), row.getValue("realm"), row.getValue("region"))
    Game.LOL -> LolEntityRequest(row.getValue("name"), row.getValue("tag"))
    Game.WOW_FOREVER -> wowForeverEntityRequest(row.getValue("name"), row.getValue("surname"), row.getValue("region"))
}

fun Game.entityRequestJson(row: Map<String, String>): JsonObject = when (this) {
    Game.WOW, Game.WOW_CLASSIC -> buildJsonObject {
        put("type", "wow")
        put("name", row["name"])
        put("region", row["region"])
        put("realm", row["realm"])
    }

    Game.LOL -> buildJsonObject {
        put("type", "lol")
        put("name", row["name"])
        put("tag", row["tag"])
    }

    Game.WOW_FOREVER -> buildJsonObject {
        put("type", "wow_forever")
        put("name", row["name"])
        put("surname", row["surname"])
        put("region", row["region"])
    }
}
