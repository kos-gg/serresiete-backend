package com.kos.views

import arrow.core.Either
import com.kos.activities.Activities
import com.kos.auth.TokenMode
import com.kos.common.error.GuildViewNotInvitable
import com.kos.common.error.InvitationNotValid
import com.kos.common.error.NotFound
import com.kos.common.error.TooMuchFollowedViews
import com.kos.common.error.ViewNotFollowed
import com.kos.common.getLeftOrNull
import com.kos.entities.domain.LolEntityRequest
import com.kos.eventsourcing.events.EventType
import com.kos.eventsourcing.events.Operation
import com.kos.plugins.accessToken
import com.kos.plugins.routeTest
import com.kos.views.ViewsTestHelper.basicSimpleWowView
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.time.OffsetDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ViewsRoutesTest {

    @Test
    fun `parsing a missing query param returns null`() {
        val result = parsePositiveIntQueryParam("page", null)
        assertEquals(null, result.getOrNull())
    }

    @Test
    fun `parsing a valid positive integer returns it`() {
        val result = parsePositiveIntQueryParam("page", "5")
        assertEquals(5, result.getOrNull())
    }

    @Test
    fun `parsing zero is rejected as an invalid query param`() {
        val result = parsePositiveIntQueryParam("page", "0")
        assertTrue(result.isLeft())
        assertEquals(
            "invalid query param[page]: 0\nallowed values: [a positive integer]",
            result.getLeftOrNull()?.message
        )
    }

    @Test
    fun `parsing a negative number is rejected as an invalid query param`() {
        val result = parsePositiveIntQueryParam("limit", "-3")
        assertTrue(result.isLeft())
        assertEquals(
            "invalid query param[limit]: -3\nallowed values: [a positive integer]",
            result.getLeftOrNull()?.message
        )
    }

    @Test
    fun `parsing a non-numeric value is rejected as an invalid query param`() {
        val result = parsePositiveIntQueryParam("page", "abc")
        assertTrue(result.isLeft())
        assertEquals(
            "invalid query param[page]: abc\nallowed values: [a positive integer]",
            result.getLeftOrNull()?.message
        )
    }

    private val viewsController = mockk<ViewsController>()
    private val activities = setOf(Activities.getAnyViews)
    private val token = accessToken("user", activities)

    private fun withViewsRoutes(test: suspend ApplicationTestBuilder.() -> Unit) =
        routeTest({ viewsRouting(viewsController) }, test = test)

    @Test
    fun `a request without token is unauthorized and never reaches the controller`() = withViewsRoutes {
        val response = client.get("/api/views")

        assertEquals(HttpStatusCode.Unauthorized, response.status)
        coVerify(exactly = 0) { viewsController.getViews(any(), any(), any()) }
    }

    @Test
    fun `a token signed with another secret is unauthorized`() = withViewsRoutes {
        val response = client.get("/api/views") { bearerAuth(accessToken("user", activities, secret = "other")) }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `a refresh token is not accepted as an access token`() = withViewsRoutes {
        val response = client.get("/api/views") { bearerAuth(accessToken("user", activities, TokenMode.REFRESH)) }

        assertEquals(HttpStatusCode.Unauthorized, response.status)
    }

    @Test
    fun `get views passes the query params and the token principal to the controller`() = withViewsRoutes {
        val expectedQuery = GetViewsQuery(Game.WOW, featured = true, page = 2, limit = 10, includeMetadata = true)
        coEvery { viewsController.getViews("user", activities, expectedQuery) } returns
                Either.Right(ViewMetadata(1) to listOf(basicSimpleWowView))

        val response = client.get("/api/views?game=wow&featured=true&page=2&limit=10&include=metadata") {
            bearerAuth(token)
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            """{"metadata":{"totalCount":1},"records":[{"id":"1","name":"name","owners":["owner"],"published":true,"entitiesIds":[],"game":"WOW","featured":false}]}""",
            response.bodyAsText()
        )
    }

    @Test
    fun `get views with an invalid page is a bad request and never reaches the controller`() = withViewsRoutes {
        val response = client.get("/api/views?page=0") { bearerAuth(token) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        coVerify(exactly = 0) { viewsController.getViews(any(), any(), any()) }
    }

    @Test
    fun `get views with an unknown game is a bad request`() = withViewsRoutes {
        val response = client.get("/api/views?game=tetris") { bearerAuth(token) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        coVerify(exactly = 0) { viewsController.getViews(any(), any(), any()) }
    }

    @Test
    fun `get view answers the controller error as a problem`() = withViewsRoutes {
        coEvery { viewsController.getView("user", "42", activities) } returns Either.Left(NotFound("42"))

        val response = client.get("/api/views/42") { bearerAuth(token) }

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals(ContentType("application", "problem+json"), response.contentType()?.withoutParameters())
    }

    @Test
    fun `create view with a malformed body is a bad request and never reaches the controller`() = withViewsRoutes {
        val response = client.post("/api/views") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"name":"missing everything else"}""")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        coVerify(exactly = 0) { viewsController.createView(any(), any(), any()) }
    }

    @Test
    fun `delete view returns the operation from the controller`() = withViewsRoutes {
        coEvery { viewsController.deleteView("user", "42", activities) } returns
                Either.Right(Operation("op-1", EventType.VIEW_TO_BE_DELETED, "42"))

        val response = client.delete("/api/views/42") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(response.bodyAsText().contains("\"id\":\"op-1\""))
    }

    @Test
    fun `get view data returns the data from the controller`() = withViewsRoutes {
        coEvery { viewsController.getViewData("user", "42", activities) } returns Either.Right(
            ViewData(
                "name",
                Game.WOW,
                null,
                emptyList()
            )
        )

        val response = client.get("/api/views/42/data") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"viewName":"name","game":"WOW","group":null,"data":[]}""", response.bodyAsText())
    }

    @Test
    fun `get view cached data returns the cached data from the controller`() = withViewsRoutes {
        coEvery { viewsController.getViewCachedData("user", "42", activities) } returns
                Either.Right(ViewData("name", Game.WOW, null, emptyList()))

        val response = client.get("/api/views/42/cached-data") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"viewName":"name","game":"WOW","group":null,"data":[]}""", response.bodyAsText())
    }

    @Test
    fun `edit view passes the id and the normalized body to the controller`() = withViewsRoutes {
        val request =
            ViewRequest("name", true, listOf(LolEntityRequest("Faker", "kr1", alias = "mid")), Game.LOL, false)
        coEvery { viewsController.editView("user", request, "42", activities) } returns
                Either.Right(Operation("op-1", EventType.VIEW_TO_BE_EDITED, "42"))

        val response = client.put("/api/views/42") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"name":"name","published":true,"entities":[{"type":"lol","name":"Faker","tag":"kr1","alias":"  mid  "}],"game":"LOL","featured":false}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `patch view passes the id and the body to the controller`() = withViewsRoutes {
        val request = ViewPatchRequest(name = "new name", game = Game.WOW)
        coEvery { viewsController.patchView("user", request, "42", activities) } returns
                Either.Right(Operation("op-1", EventType.VIEW_TO_BE_PATCHED, "42"))

        val response = client.patch("/api/views/42") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"name":"new name","game":"WOW"}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `get views passes the followed param to the controller`() = withViewsRoutes {
        val expectedQuery =
            GetViewsQuery(Game.WOW, featured = false, page = 1, limit = 5, includeMetadata = true, followed = true)
        coEvery { viewsController.getViews("user", activities, expectedQuery) } returns
                Either.Right(ViewMetadata(1) to listOf(basicSimpleWowView))

        val response = client.get("/api/views?followed=true&game=wow&page=1&limit=5&include=metadata") {
            bearerAuth(token)
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(
            """{"metadata":{"totalCount":1},"records":[{"id":"1","name":"name","owners":["owner"],"published":true,"entitiesIds":[],"game":"WOW","featured":false}]}""",
            response.bodyAsText()
        )
    }

    @Test
    fun `get views with followed false answers the same as without it`() = withViewsRoutes {
        val expectedQuery = GetViewsQuery(null, featured = false, page = null, limit = null, includeMetadata = false)
        coEvery { viewsController.getViews("user", activities, expectedQuery) } returns Either.Right(null to listOf())

        val response = client.get("/api/views?followed=false") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
    }

    @Test
    fun `follow view answers no content`() = withViewsRoutes {
        coEvery { viewsController.followView("user", "42", activities) } returns Either.Right(Unit)

        val response = client.put("/api/views/42/follow") { bearerAuth(token) }

        assertEquals(HttpStatusCode.NoContent, response.status)
        assertEquals("", response.bodyAsText())
    }

    @Test
    fun `follow view answers the controller error as a problem`() = withViewsRoutes {
        coEvery { viewsController.followView("user", "42", activities) } returns Either.Left(TooMuchFollowedViews)

        val response = client.put("/api/views/42/follow") { bearerAuth(token) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("TOO_MANY_FOLLOWED_VIEWS"))
    }

    @Test
    fun `unfollow view answers no content`() = withViewsRoutes {
        coEvery { viewsController.unfollowView("user", "42", activities) } returns Either.Right(Unit)

        val response = client.delete("/api/views/42/follow") { bearerAuth(token) }

        assertEquals(HttpStatusCode.NoContent, response.status)
        coVerify(exactly = 0) { viewsController.deleteView(any(), any(), any()) }
    }

    @Test
    fun `unfollow a view that is not followed is not found`() = withViewsRoutes {
        coEvery { viewsController.unfollowView("user", "42", activities) } returns Either.Left(ViewNotFollowed("42"))

        val response = client.delete("/api/views/42/follow") { bearerAuth(token) }

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertTrue(response.bodyAsText().contains("VIEW_NOT_FOLLOWED"))
    }

    @Test
    fun `following and unfollowing without token are unauthorized`() = withViewsRoutes {
        assertEquals(HttpStatusCode.Unauthorized, client.put("/api/views/42/follow").status)
        assertEquals(HttpStatusCode.Unauthorized, client.delete("/api/views/42/follow").status)
    }

    @Test
    fun `inviting to a view answers the token and when it expires`() = withViewsRoutes {
        coEvery { viewsController.inviteToView("user", "42", activities) } returns
                Either.Right(ViewInvitationResponse("the-token", OffsetDateTime.parse("2026-12-14T11:00:30Z")))

        val response = client.post("/api/views/42/invitations") { bearerAuth(token) }

        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals("""{"token":"the-token","expiresAt":"2026-12-14T11:00:30Z"}""", response.bodyAsText())
    }

    @Test
    fun `inviting to a view answers the controller error as a problem`() = withViewsRoutes {
        coEvery { viewsController.inviteToView("user", "42", activities) } returns Either.Left(GuildViewNotInvitable)

        val response = client.post("/api/views/42/invitations") { bearerAuth(token) }

        assertEquals(HttpStatusCode.BadRequest, response.status)
        assertTrue(response.bodyAsText().contains("GUILD_VIEW_NOT_INVITABLE"))
    }

    @Test
    fun `accepting an invitation answers the operation`() = withViewsRoutes {
        coEvery { viewsController.acceptInvitation("user", "42", "the-token", activities) } returns
                Either.Right(Operation("operation-id", EventType.VIEW_OWNER_TO_BE_JOINED, "42"))

        val response = client.post("/api/views/42/invitations/accept") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"token":"the-token"}""")
        }

        assertEquals(HttpStatusCode.OK, response.status)
        assertTrue(response.bodyAsText().contains("VIEW_OWNER_TO_BE_JOINED"))
    }

    @Test
    fun `accepting an invitation that is not valid is not found`() = withViewsRoutes {
        coEvery { viewsController.acceptInvitation("user", "42", "the-token", activities) } returns
                Either.Left(InvitationNotValid)

        val response = client.post("/api/views/42/invitations/accept") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("""{"token":"the-token"}""")
        }

        assertEquals(HttpStatusCode.NotFound, response.status)
        assertTrue(response.bodyAsText().contains("INVITATION_NOT_VALID"))
    }

    @Test
    fun `accepting an invitation without its token is a bad request`() = withViewsRoutes {
        val response = client.post("/api/views/42/invitations/accept") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody("{}")
        }

        assertEquals(HttpStatusCode.BadRequest, response.status)
    }

    @Test
    fun `inviting and accepting without token are unauthorized`() = withViewsRoutes {
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/views/42/invitations").status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/views/42/invitations/accept").status)
    }
}
