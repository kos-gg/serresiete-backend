package com.kos.common

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.TransactionManager

// Exposed uses the last connected database in transactions without a db, so connecting another one makes it the default.
suspend fun <T> whileAnotherDatabaseIsTheDefault(block: suspend () -> T): T =
    EmbeddedPostgres.start().use { other ->
        val otherDatabase = Database.connect(other.postgresDatabase)
        try {
            block()
        } finally {
            TransactionManager.closeAndUnregister(otherDatabase)
        }
    }
