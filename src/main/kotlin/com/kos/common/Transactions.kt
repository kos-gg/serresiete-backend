package com.kos.common

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction

suspend fun <T> ioTransaction(
    db: Database? = null,
    transactionIsolation: Int? = null,
    statement: suspend JdbcTransaction.() -> T
): T = withContext(Dispatchers.IO) { suspendTransaction(db, transactionIsolation, statement = statement) }
