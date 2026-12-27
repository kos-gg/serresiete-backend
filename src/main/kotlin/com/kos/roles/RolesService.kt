package com.kos.roles

import com.kos.activities.Activity
import com.kos.roles.repository.RolesActivitiesRepository
import com.kos.roles.repository.RolesRepository
import com.kos.roles.repository.UserRolesRepository

class RolesService(
    private val rolesRepository: RolesRepository,
    private val rolesActivitiesRepository: RolesActivitiesRepository,
    private val userRolesRepository: UserRolesRepository
) {
    suspend fun getRoles(): List<Role> = rolesRepository.getRoles()
    suspend fun getRole(role: Role): Pair<Role, Set<Activity>> =
        Pair(role, rolesActivitiesRepository.getActivitiesFromRole(role))

    suspend fun setActivitiesToRole(role: Role, activities: Set<Activity>) {
        rolesActivitiesRepository.updateActivitiesFromRole(role, activities)
    }

    suspend fun getUserRoles(userName: String): List<Role> = userRolesRepository.getUserRoles(userName)
    suspend fun setUserRoles(userName: String, roles: Set<Role>) = userRolesRepository.setUserRoles(userName, roles)
    suspend fun deleteUserRoles(userName: String) = userRolesRepository.setUserRoles(userName, setOf())
}