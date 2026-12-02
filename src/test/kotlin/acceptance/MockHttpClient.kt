package acceptance

import com.kos.clients.domain.GetWowRosterResponse
import com.kos.clients.domain.WowCharacterResponse
import com.kos.clients.domain.WowGuildResponse
import com.kos.clients.domain.WowMemberResponse
import io.ktor.client.*
import io.ktor.client.engine.mock.*
import io.ktor.client.request.HttpRequestData
import io.ktor.http.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.absoluteValue

private fun readResource(path: String): String =
    object {}.javaClass.classLoader.getResourceAsStream(path)!!
        .bufferedReader(Charsets.UTF_8).readText()

private val classicNamespace = Regex("(profile|static)-classic(1x|ann)?-(eu|us|kr|tw)")

private fun HttpRequestData.battlenetNamespace(): String? = headers["Battlenet-Namespace"]

private fun HttpRequestData.hasClassicNamespace(): Boolean =
    battlenetNamespace()?.let(classicNamespace::matches) == true

private fun HttpRequestData.hasMalformedClassicNamespace(): Boolean =
    battlenetNamespace()?.let { it.contains("classic") && !classicNamespace.matches(it) } == true

fun mockedClassicCharacterId(name: String): Long =
    if (name.equals("sanxei", ignoreCase = true)) mockedClassicCharacterId
    else name.lowercase().hashCode().toLong().absoluteValue

val mockHttpClient = HttpClient(MockEngine) {
    engine {
        addHandler { request ->
            val json = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
            val path = request.url.encodedPath
            when {
                request.hasMalformedClassicNamespace() -> respond("", HttpStatusCode.Forbidden, json)

                path.contains("/token") ->
                    respond(
                        readResource("acceptance/files/responses/wow-classic/blizzard-token-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                request.url.host == "www.wowhead.com" ->
                    respond(
                        """<wowhead><item><icon displayId="4593">inv_shoulder_06</icon><inventorySlot id="3">Shoulder</inventorySlot></item></wowhead>""",
                        HttpStatusCode.OK
                    )

                path.endsWith("/appearance") ->
                    respond(
                        readResource("acceptance/files/responses/wow-classic/blizzard-character-appearance-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.endsWith("/character-media") &&
                        request.headers["Battlenet-Namespace"]?.startsWith("profile-forever-") == true ->
                    respond(
                        readResource("acceptance/files/responses/wow-forever/blizzard-character-media-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.contains("/character-media") ->
                    respond(
                        readResource("acceptance/files/responses/wow-classic/blizzard-character-media-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.endsWith("/equipment") &&
                        request.headers["Battlenet-Namespace"]?.startsWith("profile-forever-") == true ->
                    respond(
                        readResource("acceptance/files/responses/wow-forever/blizzard-equipment-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.endsWith("/specializations") &&
                        request.headers["Battlenet-Namespace"]?.startsWith("profile-forever-") == true ->
                    respond(
                        readResource("acceptance/files/responses/wow-forever/blizzard-specializations-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.endsWith("/pvp-summary") &&
                        request.headers["Battlenet-Namespace"]?.startsWith("profile-forever-") == true ->
                    respond(
                        readResource("acceptance/files/responses/wow-forever/blizzard-pvp-summary-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.endsWith("/professions") &&
                        request.headers["Battlenet-Namespace"]?.startsWith("profile-forever-") == true ->
                    respond(
                        readResource("acceptance/files/responses/wow-forever/blizzard-professions-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.endsWith("/statistics") &&
                        request.headers["Battlenet-Namespace"]?.startsWith("profile-forever-") == true ->
                    respond(
                        readResource("acceptance/files/responses/wow-forever/blizzard-statistics-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.contains("/data/wow/media/") &&
                        request.headers["Battlenet-Namespace"]?.startsWith("static-forever-") == true ->
                    respond(
                        """{"assets":[{"key":"icon","value":"https://render.worldofwarcraft.com/forever-eu/icons/56/${
                            path.substringAfter("/data/wow/media/").replace("/", "-")
                        }.jpg"}]}""",
                        HttpStatusCode.OK,
                        json
                    )

                path.contains("/equipment") ->
                    respond(
                        readResource("acceptance/files/responses/wow-classic/blizzard-equipment-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.contains("/statistics") ->
                    respond(
                        readResource("acceptance/files/responses/wow-classic/blizzard-statistics-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.contains("/specializations") ->
                    respond(
                        readResource("acceptance/files/responses/wow-classic/blizzard-specializations-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.contains("/data/wow/guild/") &&
                        request.headers["Battlenet-Namespace"]?.startsWith("profile-forever-") == true ->
                    respond(
                        readResource("acceptance/files/responses/wow-forever/blizzard-guild-roster-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.contains("/data/wow/guild/") -> {
                    if (request.hasClassicNamespace()) {
                        respond(
                            readResource("acceptance/files/responses/wow-classic/blizzard-guild-roster-response.json"),
                            HttpStatusCode.OK,
                            json
                        )
                    } else {
                        val members = (MockConfig.wowGuildRosterMembers ?: emptyList()).map { (name, level, blizzardId) ->
                            WowMemberResponse(WowCharacterResponse(name, level, blizzardId))
                        }
                        respond(
                            Json.encodeToString(GetWowRosterResponse(members, WowGuildResponse(12345))),
                            HttpStatusCode.OK,
                            json
                        )
                    }
                }

                path.contains("/mythic-keystone-profile/") ->
                    respond("""{"mythic_rating":{"rating":1500.0}}""", HttpStatusCode.OK, json)

                path.contains("/profile/wow/character/") &&
                        request.headers["Battlenet-Namespace"]?.startsWith("profile-forever-") == true -> {
                    val status = MockConfig.blizzardProfileStatusOverride ?: HttpStatusCode.OK
                    val characterSlug = path.substringAfterLast("/")
                    when {
                        status != HttpStatusCode.OK -> respond("", status, json)
                        characterSlug.startsWith("nonexistententity-") ->
                            respond("", HttpStatusCode.NotFound, json)

                        characterSlug.startsWith("uncheckedentity-") ->
                            respond("", HttpStatusCode.InternalServerError, json)

                        else -> respond(
                            readResource("acceptance/files/responses/wow-forever/blizzard-character-profile-response.json"),
                            HttpStatusCode.OK,
                            json
                        )
                    }
                }

                path.contains("/profile/wow/character/") && path.endsWith("/status") -> {
                    val status = MockConfig.blizzardProfileStatusOverride ?: HttpStatusCode.OK
                    val characterName = path.removeSuffix("/status").substringAfterLast("/")
                    when {
                        status != HttpStatusCode.OK -> respond("", status, json)
                        characterName.equals("NonExistentEntity", ignoreCase = true) ->
                            respond("", HttpStatusCode.NotFound, json)

                        characterName.equals("UncheckedEntity", ignoreCase = true) ->
                            respond("", HttpStatusCode.InternalServerError, json)

                        else -> respond(
                            """{"id": ${mockedClassicCharacterId(characterName)}, "is_valid": true}""",
                            HttpStatusCode.OK,
                            json
                        )
                    }
                }

                path.contains("/profile/wow/character/") -> {
                    val status = MockConfig.blizzardProfileStatusOverride ?: HttpStatusCode.OK
                    val characterName = path.substringAfterLast("/")
                    when {
                        status != HttpStatusCode.OK -> respond("", status, json)
                        characterName.equals("NonExistentEntity", ignoreCase = true) ->
                            respond("", HttpStatusCode.NotFound, json)

                        characterName.equals("UncheckedEntity", ignoreCase = true) ->
                            respond("", HttpStatusCode.InternalServerError, json)
                        request.hasClassicNamespace() -> respond(
                            readResource("acceptance/files/responses/wow-classic/blizzard-character-profile-response.json")
                                .replaceFirst("$mockedClassicCharacterId", "${mockedClassicCharacterId(characterName)}"),
                            status,
                            json
                        )

                        else -> respond(
                            readResource("acceptance/files/responses/wow-classic/blizzard-character-profile-response.json"),
                            status,
                            json
                        )
                    }
                }

                path.contains("/mythic-plus/static-data") ->
                    respond(
                        readResource("acceptance/files/responses/wow/raiderio-expansion-seasons-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.contains("/characters/profile") -> {
                    val status = MockConfig.raiderIoProfileStatusOverride ?: HttpStatusCode.OK
                    when {
                        status != HttpStatusCode.OK -> respond("", status, json)

                        request.url.parameters["name"] == "NonExistentEntity" -> respond(
                            """{"statusCode":400,"error":"Bad Request","message":"Could not find requested character"}""",
                            HttpStatusCode.BadRequest, json
                        )

                        request.url.parameters["name"] == "UncheckedEntity" -> respond(
                            """{"statusCode":400,"error":"Bad Request","message":"Invalid request query input"}""",
                            HttpStatusCode.BadRequest, json
                        )

                        else -> respond(
                            readResource("acceptance/files/responses/wow/raiderio-profile-response.json"),
                            HttpStatusCode.OK, json
                        )
                    }
                }

                path.contains("/season-cutoffs") -> {
                    val status = MockConfig.raiderIoCutoffStatusOverride ?: HttpStatusCode.OK
                    if (status == HttpStatusCode.OK)
                        respond(
                            readResource("acceptance/files/responses/wow/raiderio-cutoff-response.json"),
                            status,
                            json
                        )
                    else
                        respond("", status, json)
                }

                path.contains("/accounts/by-riot-id") ->
                    respond(
                        readResource("acceptance/files/responses/lol/riot-get-puuid-by-riot-id-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.contains("/accounts/by-puuid") ->
                    respond(
                        readResource("acceptance/files/responses/lol/riot-get-account-by-puuid-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.contains("/summoners/by-puuid") ->
                    respond(
                        readResource("acceptance/files/responses/lol/riot-get-summoner-by-puuid-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.contains("/entries/by-puuid") ->
                    respond(
                        readResource("acceptance/files/responses/lol/riot-get-leagues-by-summoner-id.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.contains("/matches/by-puuid") ->
                    respond(
                        readResource("acceptance/files/responses/lol/riot-get-matches-by-puuid-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                path.contains("/matches/") ->
                    respond(
                        readResource("acceptance/files/responses/lol/riot-get-match-by-id-response.json"),
                        HttpStatusCode.OK,
                        json
                    )

                else -> respond("{}", HttpStatusCode.OK, json)
            }
        }
    }
}
