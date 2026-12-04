package com.kos.sources

import arrow.core.Either
import com.kos.plugins.accessToken
import com.kos.plugins.routeTest
import com.kos.sources.wow.staticdata.wowseason.Season
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals

class SourcesRoutesTest {

    private val sourcesController = mockk<SourcesController>()
    private val activities = setOf("an activity")

    private fun withSourcesRoutes(test: suspend ApplicationTestBuilder.() -> Unit) =
        routeTest({ sourcesRouting(sourcesController) }, test = test)

    @Test
    fun `a request without token is unauthorized and never reaches the controller`() = withSourcesRoutes {
        val response = client.get("/api/sources/wow/static")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { sourcesController.getWowStaticData(any(), any()) }
    }

    @Test
    fun `get wow static data returns the season from the controller`() = withSourcesRoutes {
        coEvery { sourcesController.getWowStaticData("user", activities) } returns
                Either.Right(Season(true, "Season 1", "season-1", 13, emptyList()))

        val response = client.get("/api/sources/wow/static") { bearerAuth(accessToken("user", activities)) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            """{"isCurrentSeason":true,"name":"Season 1","slug":"season-1","blizzardSeasonId":13,"dungeons":[]}""",
            response.bodyAsText()
        )
    }
}
