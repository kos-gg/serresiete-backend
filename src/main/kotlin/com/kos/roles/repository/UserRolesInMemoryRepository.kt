package com.kos.roles.repository

import com.kos.common.InMemoryRepository
import com.kos.roles.Role

class UserRolesInMemoryRepository : UserRolesRepository, InMemoryRepository {
    private val userRoles = mutableMapOf<String, List<Role>>()

    override suspend fun state(): Map<String, List<Role>> = userRoles

    override suspend fun withState(initialState: Map<String, List<Role>>): UserRolesInMemoryRepository {
        userRoles.putAll(initialState)
        return this
    }

    override suspend fun getUserRoles(userName: String): List<Role> = userRoles[userName].orEmpty()

    override suspend fun setUserRoles(userName: String, roles: Set<Role>) {
        if (roles.isEmpty()) userRoles.remove(userName)
        else userRoles[userName] = roles.toList()
    }

    override fun clear() {
        userRoles.clear()
    }
}
