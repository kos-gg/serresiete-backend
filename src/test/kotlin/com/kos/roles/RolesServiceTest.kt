package com.kos.roles

import com.kos.activities.Activities
import com.kos.activities.Activity
import com.kos.roles.repository.RolesActivitiesInMemoryRepository
import com.kos.roles.repository.RolesInMemoryRepository
import com.kos.roles.repository.UserRolesInMemoryRepository
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import kotlin.test.Test

class RolesServiceTest {
    private val rolesRepository = RolesInMemoryRepository()
    private val rolesActivitiesRepository = RolesActivitiesInMemoryRepository()
    private val userRolesRepository = UserRolesInMemoryRepository()

    @BeforeEach
    fun beforeEach() {
        rolesRepository.clear()
        rolesActivitiesRepository.clear()
        userRolesRepository.clear()
    }

    @Test
    fun `i can get roles`() {
        runBlocking {
            val expected = listOf(Role.USER)
            val service = createService(expected, mapOf())
            assertEquals(expected, service.getRoles())
        }
    }

    @Test
    fun `i can get role`() {
        runBlocking {
            val expected = Role.USER to setOf(Activities.getAnyRoles)
            val service = createService(listOf(Role.USER), mapOf(expected))
            assertEquals(expected, service.getRole(Role.USER))
        }
    }

    @Test
    fun `i can set activities to a role`() {
        runBlocking {
            val service = createService(listOf(), mapOf())
            val expected = setOf(Activities.addActivityToRole)
            service.setActivitiesToRole(Role.USER, expected)
            assertEquals(expected, rolesActivitiesRepository.state()[Role.USER])
        }
    }

    @Test
    fun `i can set the roles of a user and get them`() {
        runBlocking {
            val service = createService(listOf(), mapOf())
            service.setUserRoles("sanxei", setOf(Role.USER))
            service.setUserRoles("sanxei", setOf(Role.ADMIN))
            assertEquals(listOf(Role.ADMIN), service.getUserRoles("sanxei"))
        }
    }

    @Test
    fun `i can delete the roles of a user without touching those of the others`() {
        runBlocking {
            val service = createService(listOf(), mapOf())
            service.setUserRoles("sanxei", setOf(Role.USER, Role.ADMIN))
            service.setUserRoles("eric", setOf(Role.USER))
            service.deleteUserRoles("sanxei")
            assertEquals(listOf<Role>(), service.getUserRoles("sanxei"))
            assertEquals(listOf(Role.USER), service.getUserRoles("eric"))
        }
    }

    private suspend fun createService(
        rolesState: List<Role>,
        rolesActivitiesState: Map<Role, Set<Activity>>
    ): RolesService {
        rolesRepository.withState(rolesState)
        rolesActivitiesRepository.withState(rolesActivitiesState)
        return RolesService(rolesRepository, rolesActivitiesRepository, userRolesRepository)
    }
}