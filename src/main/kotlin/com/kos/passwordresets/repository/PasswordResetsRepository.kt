package com.kos.passwordresets.repository

import com.kos.common.WithState
import com.kos.passwordresets.PasswordReset
import com.kos.passwordresets.PasswordResetLink
import java.time.OffsetDateTime

interface PasswordResetsRepository : WithState<List<PasswordReset>, PasswordResetsRepository> {
    suspend fun insertOrRenew(reset: PasswordReset, ifRequestedBefore: OffsetDateTime): Boolean
    suspend fun get(id: String): PasswordReset?
    suspend fun getByLink(tokenHash: String, now: OffsetDateTime): PasswordReset?
    suspend fun setLink(id: String, link: PasswordResetLink)
    suspend fun deleteFromUser(userName: String)
}
