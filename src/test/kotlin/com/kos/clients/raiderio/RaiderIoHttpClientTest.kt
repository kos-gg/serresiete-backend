package com.kos.clients.raiderio

import arrow.core.Either
import com.kos.assertTrue
import com.kos.clients.ClientError
import com.kos.clients.HttpError
import com.kos.clients.NotFound
import com.kos.clients.config.RetryConfig
import com.kos.clients.config.raiderIoHttpClientConfig
import com.kos.clients.raiderio.RaiderIoHttpClientHelper.ResourceLoader.readResource
import com.kos.clients.raiderio.RaiderIoHttpClientHelper.client
import com.kos.clients.raiderio.RaiderIoHttpClientHelper.raiderioProfile
import com.kos.entities.domain.WowEntity
import com.kos.sources.wow.SeasonCutoff
import com.kos.sources.wow.WowCharacterProfile
import com.kos.sources.wow.staticdata.wowseason.Dungeon
import com.kos.sources.wow.staticdata.wowseason.Season
import io.ktor.client.*
import io.ktor.client.engine.mock.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

class RaiderIoHttpClientTest {

    private val raiderIoClient = RaiderIoHttpClient(HttpClient(client.engine) {
        raiderIoHttpClientConfig(
            RetryConfig(0, 0),
            apiKey = "test-key"
        )
    })

    @Test
    fun `test get() method with successful response`() {
        runBlocking {
            val result: Either<ClientError, WowCharacterProfile> = raiderIoClient.get(
                WowEntity(1, "region", "realm", "name", 1L)
            )
            assertEquals(Either.Right(raiderioProfile), result)
        }
    }

    @Test
    fun `test getExpansionSeasons() method with successful response`() {
        runBlocking {
            val result: Either<ClientError, List<Season>> = raiderIoClient.getExpansionSeasons(10)
            result.onLeft { fail() }
            result.onRight {
                assertEquals(it[0].name, "TWW Season 3")
                assertTrue(it[0].isCurrentSeason)
                assertTrue(
                    it[0].dungeons.contains(
                        Dungeon(
                            "Eco-Dome Al'dani",
                            "EDA",
                            542,
                            "https://cdn.raiderio.net/images/wow/icons/large/inv_112_achievement_dungeon_ecodome.jpg"
                        )
                    )
                )
            }
        }
    }

    @Test
    fun `test  cutoff() method with successful response`() {
        runBlocking {
            assertEquals(Either.Right(SeasonCutoff(1860760)), raiderIoClient.cutoff("season-tww-1"))
        }
    }

    private fun clientAnswering(status: HttpStatusCode, body: String) = RaiderIoHttpClient(
        HttpClient(MockEngine { respond(body, status, headersOf(HttpHeaders.ContentType, "application/json")) }) {
            raiderIoHttpClientConfig(RetryConfig(0, 0), apiKey = "test-key")
        }
    )

    private val character = WowEntity(1, "name", "region", "realm", 1L)

    @Test
    fun `a character raider io does not know is not found`() {
        runBlocking {
            val body = """{"statusCode":400,"error":"Bad Request","message":"Could not find requested character"}"""

            assertEquals(Either.Left(NotFound), clientAnswering(HttpStatusCode.BadRequest, body).get(character))
        }
    }

    @Test
    fun `any other bad request stays an http error`() {
        runBlocking {
            val body = """{"statusCode":400,"error":"Bad Request","message":"Invalid request query input"}"""

            assertEquals(
                Either.Left(HttpError(400, body)),
                clientAnswering(HttpStatusCode.BadRequest, body).get(character)
            )
        }
    }

    @Test
    fun `a character without active spec has an empty one`() {
        runBlocking {
            val body = readResource("unit/wow/raiderio-profile-response.json")
                .replace(Regex(""""active_spec_name"\s*:\s*"[^"]*""""), """"active_spec_name": null""")

            assertEquals(
                Either.Right(raiderioProfile.copy(spec = "")),
                clientAnswering(HttpStatusCode.OK, body).get(character)
            )
        }
    }
}
