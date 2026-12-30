package com.kos.passwords.repository

import com.kos.common.WithState
import com.kos.passwords.PasswordReset
import com.kos.passwords.PasswordResetLink
import java.time.OffsetDateTime

interface PasswordResetsRepository : WithState<List<PasswordReset>, PasswordResetsRepository> {
    suspend fun insertOrRenew(reset: PasswordReset, ifRequestedBefore: OffsetDateTime): Boolean
    suspend fun get(id: String): PasswordReset?
    suspend fun getByLink(tokenHash: String, now: OffsetDateTime): PasswordReset?
    suspend fun setLink(id: String, link: PasswordResetLink)
    suspend fun deleteFromUser(userName: String)
}
