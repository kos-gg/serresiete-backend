package com.kos.roles.repository

import com.kos.common.WithState
import com.kos.roles.Role

interface UserRolesRepository : WithState<Map<String, List<Role>>, UserRolesRepository> {
    suspend fun getUserRoles(userName: String): List<Role>
    suspend fun setUserRoles(userName: String, roles: Set<Role>)
}
