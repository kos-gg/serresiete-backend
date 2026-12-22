package com.kos.views

import arrow.core.Either
import com.kos.credentials.Credentials
import com.kos.credentials.repository.CredentialsDatabaseRepository
import com.kos.credentials.repository.CredentialsRepositoryState
import com.kos.entities.EntitiesTestHelper.basicLolEntity
import com.kos.entities.EntitiesTestHelper.basicLolEntity2
import com.kos.entities.EntitiesTestHelper.basicWowEntity
import com.kos.entities.EntitiesTestHelper.basicWowEntity2
import com.kos.entities.domain.WowEntity
import com.kos.entities.repository.EntitiesDatabaseRepository
import com.kos.entities.repository.EntitiesInMemoryRepository
import com.kos.entities.repository.EntitiesRepository
import com.kos.entities.repository.EntitiesState
import com.kos.views.ViewsTestHelper.basicSimpleGameViews
import com.kos.views.ViewsTestHelper.basicSimpleLolView
import com.kos.views.ViewsTestHelper.basicSimpleLolViews
import com.kos.views.ViewsTestHelper.basicSimpleWowView
import com.kos.views.ViewsTestHelper.featured
import com.kos.views.ViewsTestHelper.gigaSimpleGameViews
import com.kos.views.ViewsTestHelper.id
import com.kos.views.ViewsTestHelper.name
import com.kos.views.ViewsTestHelper.owner
import com.kos.views.ViewsTestHelper.published
import com.kos.views.repository.ViewsDatabaseRepository
import com.kos.views.repository.ViewsInMemoryRepository
import com.kos.views.repository.ViewsRepository
import com.kos.views.repository.ViewsState
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import java.time.OffsetDateTime
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals

abstract class ViewsRepositoryTest {
    abstract val repository: ViewsRepository
    abstract val entitiesRepository: EntitiesRepository

    abstract suspend fun givenUsers(vararg userNames: String)

    @Test
    fun `given a repository with views i can retrieve the views of a game`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(basicSimpleGameViews, listOf()))
            assertEquals(
                basicSimpleLolViews,
                repositoryWithState.getViews(GetViewsQuery(Game.LOL, featured, null, null, true)).second
            )
        }
    }

    @Test
    fun `i can get views returns wow featured views`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(basicSimpleGameViews, listOf()))
            assertEquals(
                listOf(basicSimpleWowView.copy(id = "3", featured = true)),
                repositoryWithState.getViews(GetViewsQuery(Game.WOW, true, null, null, true)).second
            )
        }
    }

    @Test
    fun `i can get views returns only featured views if featured parameter is true`() {
        runBlocking {
            val notFeaturedLolView = basicSimpleLolView.copy(id = "4", featured = false)
            val featuredWowView = basicSimpleWowView.copy(id = "3", featured = true)
            val notFeaturedWowView = basicSimpleWowView.copy(id = "5", featured = false)

            val repositoryWithState =
                repository.withState(
                    ViewsState(
                        listOf(featuredWowView, notFeaturedLolView, notFeaturedWowView),
                        listOf()
                    )
                )
            assertEquals(
                listOf(featuredWowView),
                repositoryWithState.getViews(GetViewsQuery(Game.WOW, true, null, null, true)).second
            )
        }
    }

    @Test
    fun `i can get views returns only one view since the limit is 1`() {
        runBlocking {
            val limit = 1
            val repositoryWithState = repository.withState(ViewsState(gigaSimpleGameViews, listOf()))

            val views = repositoryWithState.getViews(GetViewsQuery(Game.LOL, false, null, limit, true))

            assertEquals(listOf(basicSimpleLolView), views.second)
            assertEquals(gigaSimpleGameViews.count { it.game == Game.LOL }, views.first.totalCount)
        }
    }

    @Test
    fun `i can get views returns empty since the page and limit goes beyond actual rows in repository`() {
        runBlocking {
            val page = 2
            val limit = 5
            val repositoryWithState = repository.withState(ViewsState(gigaSimpleGameViews, listOf()))
            val views = repositoryWithState.getViews(GetViewsQuery(null, false, page, limit, true))
            assertEquals(gigaSimpleGameViews.takeLast(4), views.second)
            assertEquals(gigaSimpleGameViews.size, views.first.totalCount)
        }
    }

    @Test
    fun `totalCount in metadata reflects the game and featured filters, not the whole repository`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(gigaSimpleGameViews, listOf()))

            val views = repositoryWithState.getViews(GetViewsQuery(Game.WOW, true, null, null, true))

            val expectedFiltered = gigaSimpleGameViews.filter { it.game == Game.WOW && it.featured }
            assertEquals(expectedFiltered, views.second)
            assertEquals(expectedFiltered.size, views.first.totalCount)
        }
    }

    @Test
    fun `totalCount in metadata stays equal to the full filtered count across pages`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(gigaSimpleGameViews, listOf()))
            val expectedTotal = gigaSimpleGameViews.count { it.game == Game.LOL }

            val firstPage = repositoryWithState.getViews(GetViewsQuery(Game.LOL, false, 1, 2, true))
            val secondPage = repositoryWithState.getViews(GetViewsQuery(Game.LOL, false, 2, 2, true))

            assertEquals(expectedTotal, firstPage.first.totalCount)
            assertEquals(expectedTotal, secondPage.first.totalCount)
        }
    }

    @Test
    fun `totalCount is null when includeMetadata is false, but records are still filtered and paginated`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(gigaSimpleGameViews, listOf()))

            val views = repositoryWithState.getViews(GetViewsQuery(Game.LOL, false, null, 1, false))

            assertEquals(listOf(basicSimpleLolView), views.second)
            assertEquals(null, views.first.totalCount)
        }
    }

    @Test
    fun `getViews assembles each view's own entities and does not mix them up between views`() {
        runBlocking {
            entitiesRepository.withState(
                EntitiesState(
                    wowEntities = listOf(basicWowEntity, basicWowEntity2),
                    wowClassicEntities = listOf(),
                    lolEntities = listOf()
                )
            )
            val viewA = basicSimpleWowView.copy(id = "view-a", entitiesIds = listOf(basicWowEntity.id))
            val viewB = basicSimpleWowView.copy(id = "view-b", entitiesIds = listOf(basicWowEntity2.id))
            repository.withState(
                ViewsState(
                    listOf(viewA, viewB),
                    listOf(
                        ViewEntity(basicWowEntity.id, viewA.id, "alias-a"),
                        ViewEntity(basicWowEntity2.id, viewB.id, "alias-b")
                    )
                )
            )

            val views = repository.getViews(GetViewsQuery(Game.WOW, false, null, null, false)).second

            assertEquals(listOf(basicWowEntity.id), views.first { it.id == "view-a" }.entitiesIds)
            assertEquals(listOf(basicWowEntity2.id), views.first { it.id == "view-b" }.entitiesIds)
        }
    }


    @Test
    fun `i can get views returns all featured views`() {
        runBlocking {
            val featuredLolView = basicSimpleLolView.copy(id = "4", featured = true)
            val featuredWowView = basicSimpleWowView.copy(id = "3", featured = true)

            val repositoryWithState =
                repository.withState(ViewsState(basicSimpleGameViews.plus(featuredLolView), listOf()))
            assertEquals(
                listOf(featuredWowView, featuredLolView),
                repositoryWithState.getViews(GetViewsQuery(null, true, null, null, true)).second
            )
        }
    }

    @Test
    fun `given a repository with views i can retrieve them`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))
            assertEquals(
                listOf(basicSimpleWowView),
                repositoryWithState.getOwnViews(owner, GetViewsQuery(null, false, null, null, false)).second
            )
        }
    }

    @Test
    fun `getOwnViews with a query filters by owner, game, and featured, and includes totalCount`() {
        runBlocking {
            val myLolView1 = basicSimpleLolView.copy(id = "own-1", owners = listOf(owner))
            val myLolView2 = basicSimpleLolView.copy(id = "own-2", owners = listOf(owner), featured = true)
            val myWowView = basicSimpleWowView.copy(id = "own-3", owners = listOf(owner))
            val someoneElsesView = basicSimpleLolView.copy(id = "other-1", owners = listOf("someone-else"))

            val repositoryWithState = repository.withState(
                ViewsState(listOf(myLolView1, myLolView2, myWowView, someoneElsesView), listOf())
            )

            val result =
                repositoryWithState.getOwnViews(owner, GetViewsQuery(Game.LOL, false, null, null, true))

            assertEquals(listOf(myLolView1, myLolView2), result.second)
            assertEquals(2, result.first.totalCount)
        }
    }

    @Test
    fun `getOwnViews with a query paginates results`() {
        runBlocking {
            val myViews = (1..3).map { basicSimpleLolView.copy(id = "own-$it", owners = listOf(owner)) }
            val repositoryWithState = repository.withState(ViewsState(myViews, listOf()))

            val page = repositoryWithState.getOwnViews(owner, GetViewsQuery(null, false, 2, 1, false))

            assertEquals(listOf(myViews[1]), page.second)
            assertEquals(null, page.first.totalCount)
        }
    }

    @Test
    fun `a view is among the own views of each of its owners`() {
        runBlocking {
            val sharedView = basicSimpleWowView.copy(owners = listOf(owner, "sanxei"))
            val repositoryWithState = repository.withState(ViewsState(listOf(sharedView), listOf()))

            assertEquals(listOf(sharedView), repositoryWithState.getOwnViews(owner, allViews).second)
            assertEquals(listOf(sharedView), repositoryWithState.getOwnViews("sanxei", allViews).second)
            assertEquals(listOf(), repositoryWithState.getOwnViews("someone-else", allViews).second)
        }
    }

    @Test
    fun `i can add an owner to a view`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))

            repositoryWithState.addOwner(id, "sanxei")

            assertEquals(listOf(owner, "sanxei"), repositoryWithState.get(id)?.owners)
        }
    }

    @Test
    fun `adding an owner a view already has changes nothing`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))

            repositoryWithState.addOwner(id, owner)

            assertEquals(listOf(owner), repositoryWithState.get(id)?.owners)
        }
    }

    @Test
    fun `removing an owner who is not the last one keeps the view with the remaining owners`() {
        runBlocking {
            val sharedView = basicSimpleWowView.copy(owners = listOf(owner, "sanxei"))
            val repositoryWithState = repository.withState(ViewsState(listOf(sharedView), listOf()))

            val remainingOwners = repositoryWithState.removeOwner(id, owner)

            assertEquals(listOf("sanxei"), remainingOwners)
            assertEquals(listOf("sanxei"), repositoryWithState.get(id)?.owners)
        }
    }

    @Test
    fun `removing the last owner deletes the view`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))

            val remainingOwners = repositoryWithState.removeOwner(id, owner)

            assertEquals(listOf(), remainingOwners)
            assertEquals(null, repositoryWithState.get(id))
        }
    }

    @Test
    fun `removing someone who is not an owner changes nothing`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))

            val remainingOwners = repositoryWithState.removeOwner(id, "someone-else")

            assertEquals(listOf(owner), remainingOwners)
            assertEquals(basicSimpleWowView, repositoryWithState.get(id))
        }
    }

    private val allViews = GetViewsQuery(null, false, null, null, false)

    @Test
    fun `a followed view is among the followed views of its follower only`() {
        runBlocking {
            givenUsers("sanxei", "eric")
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))

            assertEquals(true, repositoryWithState.addFollower(id, "sanxei"))

            assertEquals(listOf(basicSimpleWowView), repositoryWithState.getFollowedViews("sanxei", allViews).second)
            assertEquals(listOf(), repositoryWithState.getFollowedViews("eric", allViews).second)
            assertEquals(listOf(), repositoryWithState.getOwnViews("sanxei", allViews).second)
        }
    }

    @Test
    fun `following a view twice changes nothing`() {
        runBlocking {
            givenUsers("sanxei")
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))

            assertEquals(true, repositoryWithState.addFollower(id, "sanxei"))
            assertEquals(true, repositoryWithState.addFollower(id, "sanxei"))

            assertEquals(listOf(basicSimpleWowView), repositoryWithState.getFollowedViews("sanxei", allViews).second)
            assertEquals(true, repositoryWithState.removeFollower(id, "sanxei"))
            assertEquals(listOf(), repositoryWithState.getFollowedViews("sanxei", allViews).second)
        }
    }

    @Test
    fun `a view that does not exist can't be followed`() {
        runBlocking {
            givenUsers("sanxei")

            assertEquals(false, repository.addFollower(id, "sanxei"))
        }
    }

    @Test
    fun `removing a follower keeps the other followers of the view`() {
        runBlocking {
            givenUsers("sanxei", "eric")
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))
            repositoryWithState.addFollower(id, "sanxei")
            repositoryWithState.addFollower(id, "eric")

            assertEquals(true, repositoryWithState.removeFollower(id, "sanxei"))

            assertEquals(listOf(), repositoryWithState.getFollowedViews("sanxei", allViews).second)
            assertEquals(listOf(basicSimpleWowView), repositoryWithState.getFollowedViews("eric", allViews).second)
        }
    }

    @Test
    fun `removing someone who does not follow the view removes nothing`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))

            assertEquals(false, repositoryWithState.removeFollower(id, "sanxei"))
        }
    }

    @Test
    fun `deleting a view removes its followers`() {
        runBlocking {
            givenUsers("sanxei")
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))
            repositoryWithState.addFollower(id, "sanxei")

            repositoryWithState.delete(id)

            assertEquals(false, repositoryWithState.removeFollower(id, "sanxei"))
        }
    }

    @Test
    fun `the last owner leaving a view removes its followers`() {
        runBlocking {
            givenUsers("sanxei")
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))
            repositoryWithState.addFollower(id, "sanxei")

            repositoryWithState.removeOwner(id, owner)

            assertEquals(false, repositoryWithState.removeFollower(id, "sanxei"))
        }
    }

    @Test
    fun `a follower who becomes an owner stops following the view`() {
        runBlocking {
            givenUsers("sanxei", "eric")
            val otherView = basicSimpleWowView.copy(id = "2")
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView, otherView), listOf()))
            repositoryWithState.addFollower(id, "sanxei")
            repositoryWithState.addFollower(id, "eric")
            repositoryWithState.addFollower(otherView.id, "sanxei")

            repositoryWithState.addOwner(id, "sanxei")

            assertEquals(listOf(otherView), repositoryWithState.getFollowedViews("sanxei", allViews).second)
            assertEquals(
                listOf(id), repositoryWithState.getFollowedViews("eric", allViews).second.map { it.id }
            )
        }
    }

    @Test
    fun `an unpublished view is not among the followed views until it is published again`() {
        runBlocking {
            givenUsers("sanxei")
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))
            repositoryWithState.addFollower(id, "sanxei")

            repositoryWithState.patch(id, null, false, null, null)
            assertEquals(listOf(), repositoryWithState.getFollowedViews("sanxei", allViews).second)

            repositoryWithState.patch(id, null, true, null, null)
            assertEquals(listOf(basicSimpleWowView), repositoryWithState.getFollowedViews("sanxei", allViews).second)
        }
    }

    private val now = OffsetDateTime.parse("2026-12-14T10:00:00Z")
    private val invitation = ViewInvitation(id, "token-hash", owner, now.plusHours(1))

    @Test
    fun `a view can not be synced again until its next sync`() {
        runBlocking {
            val repositoryWithState = repository.withState(
                ViewsState(listOf(basicSimpleWowView, basicSimpleWowView.copy(id = "2")), listOf())
            )
            val nextSyncAt = now.plusMinutes(5)
            suspend fun reserve(viewId: String, at: OffsetDateTime) =
                repositoryWithState.reserveSync(viewId, at, at.plusMinutes(5)).mapLeft { it.toInstant() }

            assertEquals(Either.Right(Unit), reserve(id, now))
            assertEquals(Either.Left(nextSyncAt.toInstant()), reserve(id, now.plusMinutes(4)))
            assertEquals(Either.Right(Unit), reserve("2", now.plusMinutes(4)))
            assertEquals(Either.Right(Unit), reserve(id, nextSyncAt))
        }
    }

    @Test
    fun `an invitation can be used until it expires`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))

            assertEquals(true, repositoryWithState.addInvitationIfOwner(invitation, now))

            assertEquals(true, repositoryWithState.hasInvitation(id, "token-hash", now.plusMinutes(59)))
            assertEquals(false, repositoryWithState.hasInvitation(id, "token-hash", now.plusHours(1)))
            assertEquals(null, repositoryWithState.useInvitation(id, "token-hash", now.plusHours(1)))
            assertEquals(invitation, repositoryWithState.useInvitation(id, "token-hash", now.plusMinutes(59)))
        }
    }

    @Test
    fun `an invitation is used only once and is given back when used`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))
            repositoryWithState.addInvitationIfOwner(invitation, now)
            repositoryWithState.addInvitationIfOwner(invitation.copy(tokenHash = "other-hash"), now)

            assertEquals(invitation, repositoryWithState.useInvitation(id, "token-hash", now))

            assertEquals(null, repositoryWithState.useInvitation(id, "token-hash", now))
            assertEquals(false, repositoryWithState.hasInvitation(id, "token-hash", now))
            assertEquals(true, repositoryWithState.hasInvitation(id, "other-hash", now))
        }
    }

    @Test
    fun `an invitation is only for its view`() {
        runBlocking {
            val otherView = basicSimpleWowView.copy(id = "2")
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView, otherView), listOf()))
            repositoryWithState.addInvitationIfOwner(invitation, now)

            assertEquals(false, repositoryWithState.hasInvitation(otherView.id, "token-hash", now))
            assertEquals(null, repositoryWithState.useInvitation(otherView.id, "token-hash", now))
            assertEquals(true, repositoryWithState.hasInvitation(id, "token-hash", now))
        }
    }

    @Test
    fun `only an owner of the view can invite`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))

            assertEquals(false, repositoryWithState.addInvitationIfOwner(invitation.copy(createdBy = "sanxei"), now))
            assertEquals(false, repositoryWithState.addInvitationIfOwner(invitation.copy(viewId = "2"), now))

            assertEquals(false, repositoryWithState.hasInvitation(id, "token-hash", now))
        }
    }

    @Test
    fun `an owner leaving a view takes their invitations with them`() {
        runBlocking {
            val sharedView = basicSimpleWowView.copy(owners = listOf(owner, "sanxei"))
            val repositoryWithState = repository.withState(ViewsState(listOf(sharedView), listOf()))
            repositoryWithState.addInvitationIfOwner(invitation, now)
            repositoryWithState.addInvitationIfOwner(invitation.copy(tokenHash = "other-hash", createdBy = "sanxei"), now)

            repositoryWithState.removeOwner(id, owner)

            assertEquals(false, repositoryWithState.hasInvitation(id, "token-hash", now))
            assertEquals(true, repositoryWithState.hasInvitation(id, "other-hash", now))
        }
    }

    @Test
    fun `deleting a view removes its invitations`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))
            repositoryWithState.addInvitationIfOwner(invitation, now)

            repositoryWithState.delete(id)

            assertEquals(false, repositoryWithState.hasInvitation(id, "token-hash", now))
        }
    }

    @Test
    fun `adding an invitation removes the expired ones`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))
            val expiringFirst = invitation
            val expiringLater = invitation.copy(tokenHash = "later", expiresAt = now.plusHours(2))
            val added = invitation.copy(tokenHash = "added", expiresAt = now.plusHours(3))
            repositoryWithState.addInvitationIfOwner(expiringFirst, now)
            repositoryWithState.addInvitationIfOwner(expiringLater, now)

            repositoryWithState.addInvitationIfOwner(added, expiringFirst.expiresAt)

            val whenAllWereValid = now
            assertEquals(false, repositoryWithState.hasInvitation(id, expiringFirst.tokenHash, whenAllWereValid))
            assertEquals(true, repositoryWithState.hasInvitation(id, expiringLater.tokenHash, whenAllWereValid))
            assertEquals(true, repositoryWithState.hasInvitation(id, added.tokenHash, whenAllWereValid))
        }
    }

    @Test
    fun `getFollowedViews filters by game and paginates, and totalCount counts every page`() {
        runBlocking {
            givenUsers("sanxei")
            val lolViews = (1..3).map { basicSimpleLolView.copy(id = "lol-$it") }
            val wowView = basicSimpleWowView.copy(id = "wow-1")
            val repositoryWithState = repository.withState(ViewsState(lolViews + wowView, listOf()))
            (lolViews + wowView).forEach { repositoryWithState.addFollower(it.id, "sanxei") }

            val (metadata, views) =
                repositoryWithState.getFollowedViews("sanxei", GetViewsQuery(Game.LOL, false, 2, 1, true))

            assertEquals(listOf(lolViews[1]), views)
            assertEquals(3, metadata.totalCount)
        }
    }


    @Test
    fun `given a repository with views i can retrieve a certain view`() {
        runBlocking {
            val repositoryWithState = repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))
            assertEquals(basicSimpleWowView, repositoryWithState.get(id))
        }
    }

    @Test
    fun `given an empty repository, trying to retrieve a certain view returns null`() {
        runBlocking {
            assertEquals(null, repository.get(id))
        }
    }

    @Test
    fun `given an empty repository i can insert views`() {
        runBlocking {
            val id = UUID.randomUUID().toString()
            val res = repository.create(id, name, owner, listOf(), Game.WOW, false)
            assertEquals(listOf(owner), res.owners)
            assertEquals(listOf(owner), repository.get(id)?.owners)
            assertEquals(name, res.name)
            assertEquals(listOf(), res.entitiesIds)
            assertEquals(id, res.id)
            assertEquals(Game.WOW, res.game)
            assert(repository.state().views.size == 1)
        }
    }

    @Test
    fun `given a repository with a view i can edit it`() {
        runBlocking {
            repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))
            entitiesRepository.withState(
                EntitiesState(
                    wowEntities = listOf(basicWowEntity),
                    wowClassicEntities = listOf(),
                    lolEntities = listOf()
                )
            )
            val res = repository.edit(id, "name2", published, listOf(1L).map { it to "alias" }, featured)
            val finalState = repository.state()
            assertEquals(ViewModified(id, "name2", published, listOf(1), featured), res)
            val viewWithEntities = basicSimpleWowView.copy(name = "name2", entitiesIds = listOf(1))
            assertEquals(
                finalState,
                ViewsState(
                    listOf(viewWithEntities),
                    viewWithEntities.entitiesIds.map { ViewEntity(it, viewWithEntities.id, "alias") })
            )
        }
    }

    @Test
    fun `given a repository with a view i can edit more than one character`() {
        runBlocking {
            repository.withState(
                ViewsState(
                    listOf(basicSimpleWowView),
                    basicSimpleWowView.entitiesIds.map { ViewEntity(it, basicSimpleWowView.id, "alias") })
            )
            entitiesRepository.withState(
                EntitiesState(
                    wowEntities = (1..4).map {
                        WowEntity(
                            it.toLong(),
                            it.toString(),
                            it.toString(),
                            it.toString(),
                            it.toLong()
                        )
                    },
                    wowClassicEntities = listOf(),
                    lolEntities = listOf()
                )
            )
            val edit = repository.edit(id, "name", published, listOf(1L, 2L, 3L, 4L).map { it to "alias" }, featured)
            val finalState = repository.state()
            assertEquals(ViewModified(id, "name", published, listOf(1, 2, 3, 4), featured), edit)
            val viewWithEntities = basicSimpleWowView.copy(entitiesIds = listOf(1, 2, 3, 4))
            assertEquals(
                finalState,
                ViewsState(
                    listOf(viewWithEntities),
                    viewWithEntities.entitiesIds.map { ViewEntity(it, viewWithEntities.id, "alias") })
            )
        }
    }

    @Test
    fun `given a repository with a view i can delete it`() {
        runBlocking {
            repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))
            repository.delete(id)
            val finalState = repository.state().views
            assertEquals(finalState, listOf())
        }
    }

    @Test
    fun `given a repository with a view i can patch it`() {
        runBlocking {
            val repo = repository.withState(
                ViewsState(
                    listOf(basicSimpleWowView),
                    basicSimpleWowView.entitiesIds.map { ViewEntity(it, basicSimpleWowView.id, "alias") })
            )
            val patchedName = "new-name"
            val expectedPatchedView = ViewPatched(basicSimpleWowView.id, patchedName, null, null, true)
            val patch = repo.patch(basicSimpleWowView.id, patchedName, null, null, true)
            val patchedView = repo.state().views.first()
            assertEquals(expectedPatchedView, patch)
            assertEquals(basicSimpleWowView.id, patchedView.id)
            assertEquals(basicSimpleWowView.published, patchedView.published)
            assertEquals(basicSimpleWowView.entitiesIds, patchedView.entitiesIds)
            assertEquals(true, patchedView.featured)
            assertEquals(patchedName, patchedView.name)
        }
    }

    @Test
    fun `given a repository with a view i can patch more than one field`() {
        runBlocking {
            repository.withState(
                ViewsState(
                    listOf(basicSimpleWowView),
                    basicSimpleWowView.entitiesIds.map { ViewEntity(it, basicSimpleWowView.id, "alias") })
            )
            entitiesRepository.withState(
                EntitiesState(
                    wowEntities = (1..3).map {
                        WowEntity(
                            it.toLong(),
                            it.toString(),
                            it.toString(),
                            it.toString(),
                            it.toLong()
                        )
                    },
                    wowClassicEntities = listOf(),
                    lolEntities = listOf()
                )
            )
            val characters: List<Long> = listOf(1, 2, 3)
            val patchedName = "new-name"
            val patchedPublish = false
            val patch = repository.patch(
                basicSimpleWowView.id,
                patchedName,
                patchedPublish,
                characters.map { it to "alias" },
                featured
            )
            val patchedView = repository.state().views.first()
            assertEquals(ViewPatched(basicSimpleWowView.id, patchedName, patchedPublish, characters, featured), patch)
            assertEquals(basicSimpleWowView.id, patchedView.id)
            assertEquals(patchedPublish, patchedView.published)
            assertEquals(characters, patchedView.entitiesIds)
            assertEquals(patchedName, patchedView.name)
        }
    }

    @Test
    fun `associateEntitiesIdsToView adds the entities to both the view's entitiesIds and its view entities`() {
        runBlocking {
            repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))
            entitiesRepository.withState(
                EntitiesState(
                    wowEntities = listOf(basicWowEntity, basicWowEntity2),
                    wowClassicEntities = listOf(),
                    lolEntities = listOf()
                )
            )

            repository.associateEntitiesIdsToView(
                listOf(basicWowEntity.id to "alias-a", basicWowEntity2.id to null),
                basicSimpleWowView.id
            )

            val updatedView = repository.get(basicSimpleWowView.id)!!
            assertEquals(
                (basicSimpleWowView.entitiesIds + listOf(basicWowEntity.id, basicWowEntity2.id)).toSet(),
                updatedView.entitiesIds.toSet()
            )
            assertEquals(
                ViewEntity(basicWowEntity.id, basicSimpleWowView.id, "alias-a"),
                repository.getViewEntity(basicSimpleWowView.id, basicWowEntity.id)
            )
        }
    }

    @Test
    fun `disassociateEntitiesFromView removes the entities from both the view's entitiesIds and its view entities`() {
        runBlocking {
            entitiesRepository.withState(
                EntitiesState(
                    wowEntities = listOf(basicWowEntity, basicWowEntity2),
                    wowClassicEntities = listOf(),
                    lolEntities = listOf()
                )
            )
            val viewWithBothEntities = basicSimpleWowView.copy(
                entitiesIds = listOf(basicWowEntity.id, basicWowEntity2.id)
            )
            repository.withState(
                ViewsState(
                    listOf(viewWithBothEntities),
                    listOf(
                        ViewEntity(basicWowEntity.id, viewWithBothEntities.id, "alias-a"),
                        ViewEntity(basicWowEntity2.id, viewWithBothEntities.id, "alias-b")
                    )
                )
            )

            repository.disassociateEntitiesFromView(setOf(basicWowEntity.id), viewWithBothEntities.id)

            val updatedView = repository.get(viewWithBothEntities.id)!!
            assertEquals(listOf(basicWowEntity2.id), updatedView.entitiesIds)
            assertEquals(null, repository.getViewEntity(viewWithBothEntities.id, basicWowEntity.id))
            assertEquals(
                ViewEntity(basicWowEntity2.id, viewWithBothEntities.id, "alias-b"),
                repository.getViewEntity(viewWithBothEntities.id, basicWowEntity2.id)
            )
        }
    }

    @Test
    fun `given a repository with view entities i can retrieve then `() {
        runBlocking {
            val lolEntities = listOf(basicLolEntity, basicLolEntity2)
            val alias = "kako"
            val viewEntityOne = ViewEntity(basicLolEntity.id, basicSimpleLolView.id, alias)
            val viewEntityTwo = ViewEntity(basicLolEntity2.id, basicSimpleLolView.id, null)
            entitiesRepository.withState(
                EntitiesState(
                    wowEntities = listOf(),
                    wowClassicEntities = listOf(),
                    lolEntities = listOf(basicLolEntity, basicLolEntity2)
                )
            )
            repository.withState(
                ViewsState(
                    listOf(basicSimpleLolView.copy(entitiesIds = lolEntities.map { it.id })),
                    listOf(viewEntityOne, viewEntityTwo)
                )
            )
            assertEquals(
                ViewEntity(viewEntityOne.entityId, basicSimpleLolView.id, alias),
                repository.getViewEntity(basicSimpleLolView.id, viewEntityOne.entityId)
            )
        }
    }

    @Test
    fun `i can retrieve every view entity of a view with its alias`() {
        runBlocking {
            val viewEntityOne = ViewEntity(basicLolEntity.id, basicSimpleLolView.id, "kako")
            val viewEntityTwo = ViewEntity(basicLolEntity2.id, basicSimpleLolView.id, null)
            val otherView = basicSimpleLolView.copy(id = "other", entitiesIds = listOf(basicLolEntity.id))
            entitiesRepository.withState(
                EntitiesState(
                    wowEntities = listOf(),
                    wowClassicEntities = listOf(),
                    lolEntities = listOf(basicLolEntity, basicLolEntity2)
                )
            )
            repository.withState(
                ViewsState(
                    listOf(
                        basicSimpleLolView.copy(entitiesIds = listOf(basicLolEntity.id, basicLolEntity2.id)),
                        otherView
                    ),
                    listOf(viewEntityOne, viewEntityTwo, ViewEntity(basicLolEntity.id, otherView.id, "other alias"))
                )
            )
            assertEquals(
                setOf(viewEntityOne, viewEntityTwo),
                repository.getViewEntities(basicSimpleLolView.id).toSet()
            )
        }
    }

    @Test
    fun `given an empty repository i can insert and retrieve views with extra arguments `() {
        runBlocking {
            val expected = SimpleView(
                "id",
                "name",
                listOf("owner"),
                true,
                listOf(),
                Game.WOW_CLASSIC,
                false,
                WowExtraArguments(true)
            )

            val insertResult =
                repository.create(
                    expected.id,
                    expected.name,
                    expected.owners.single(),
                    listOf(),
                    expected.game,
                    expected.featured,
                    expected.extraArguments
                )

            val getResult = repository.get("id")

            assertEquals(expected, insertResult)
            assertEquals(expected, getResult)
        }
    }
}

class ViewsInMemoryRepositoryTest : ViewsRepositoryTest() {
    override val repository = ViewsInMemoryRepository()
    override val entitiesRepository: EntitiesRepository = EntitiesInMemoryRepository()

    override suspend fun givenUsers(vararg userNames: String) = Unit

    @BeforeEach
    fun beforeEach() {
        repository.clear()
    }
}

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ViewsDatabaseRepositoryTest : ViewsRepositoryTest() {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    override val repository = ViewsDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))
    override val entitiesRepository: EntitiesRepository =
        EntitiesDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))
    private val credentialsRepository =
        CredentialsDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))

    override suspend fun givenUsers(vararg userNames: String) {
        credentialsRepository.withState(
            CredentialsRepositoryState(userNames.map { Credentials(it, "password") }, mapOf())
        )
    }

    @Test
    fun `only one of the simultaneous uses of an invitation succeeds`() {
        runBlocking {
            val now = OffsetDateTime.now()
            repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))

            repeat(20) { attempt ->
                repository.addInvitationIfOwner(ViewInvitation(id, "hash-$attempt", owner, now.plusHours(1)), now)

                val uses = List(5) { async(Dispatchers.IO) { repository.useInvitation(id, "hash-$attempt", now) } }

                assertEquals(listOf(owner), uses.awaitAll().mapNotNull { it?.createdBy })
            }
        }
    }

    @Test
    fun `only one of the simultaneous syncs of a view is let through`() {
        runBlocking {
            val now = OffsetDateTime.now()
            repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))

            repeat(20) { attempt ->
                val at = now.plusMinutes(5L * attempt)

                val syncs = List(5) { async(Dispatchers.IO) { repository.reserveSync(id, at, at.plusMinutes(5)) } }

                assertEquals(1, syncs.awaitAll().count { it.isRight() })
            }
        }
    }

    @Test
    fun `deleting a user removes them from the followers of the views`() {
        runBlocking {
            givenUsers("sanxei", "eric")
            repository.withState(ViewsState(listOf(basicSimpleWowView), listOf()))
            repository.addFollower(id, "sanxei")
            repository.addFollower(id, "eric")

            credentialsRepository.deleteCredentials("sanxei")

            assertEquals(false, repository.removeFollower(id, "sanxei"))
            assertEquals(true, repository.removeFollower(id, "eric"))
        }
    }

    @BeforeEach
    fun beforeEach() {
        flyway.clean()
        flyway.migrate()
    }

    @AfterAll
    fun afterAll() {
        embeddedPostgres.close()
    }
}