package com.kos.roles

import com.kos.common.whileAnotherDatabaseIsTheDefault
import com.kos.roles.repository.UserRolesDatabaseRepository
import com.kos.roles.repository.UserRolesInMemoryRepository
import com.kos.roles.repository.UserRolesRepository
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.TestInstance
import kotlin.test.Test
import kotlin.test.assertEquals

abstract class UserRolesRepositoryTest {

    abstract val repository: UserRolesRepository

    private val userRoles = mapOf("sanxei" to listOf(Role.USER, Role.ADMIN), "eric" to listOf(Role.USER))

    @Test
    fun `i can get the roles of a user`() {
        runBlocking {
            val repositoryWithState = repository.withState(userRoles)
            assertEquals(listOf(Role.USER, Role.ADMIN), repositoryWithState.getUserRoles("sanxei"))
            assertEquals(listOf(), repositoryWithState.getUserRoles("ghost"))
        }
    }

    @Test
    fun `i can set the roles of a user without roles`() {
        runBlocking {
            repository.setUserRoles("sanxei", setOf(Role.USER, Role.ADMIN, Role.SERVICE))
            assertEquals(listOf(Role.USER, Role.ADMIN, Role.SERVICE), repository.getUserRoles("sanxei"))
        }
    }

    @Test
    fun `setting the roles of a user replaces only theirs`() {
        runBlocking {
            val repositoryWithState = repository.withState(userRoles)
            repositoryWithState.setUserRoles("sanxei", setOf(Role.SERVICE))
            assertEquals(
                mapOf("sanxei" to listOf(Role.SERVICE), "eric" to listOf(Role.USER)), repositoryWithState.state()
            )
        }
    }

    @Test
    fun `setting no roles removes the ones the user had`() {
        runBlocking {
            val repositoryWithState = repository.withState(userRoles)
            repositoryWithState.setUserRoles("sanxei", setOf())
            assertEquals(mapOf("eric" to listOf(Role.USER)), repositoryWithState.state())
        }
    }
}

class UserRolesInMemoryRepositoryTest : UserRolesRepositoryTest() {
    override val repository = UserRolesInMemoryRepository()

    @BeforeEach
    fun beforeEach() {
        repository.clear()
    }
}

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UserRolesDatabaseRepositoryTest : UserRolesRepositoryTest() {
    private val embeddedPostgres = EmbeddedPostgres.start()

    private val flyway = Flyway
        .configure()
        .locations("db/migration/test")
        .dataSource(embeddedPostgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    override val repository = UserRolesDatabaseRepository(Database.connect(embeddedPostgres.postgresDatabase))

    @BeforeEach
    fun beforeEach() {
        flyway.clean()
        flyway.migrate()
    }

    @AfterAll
    fun afterAll() {
        embeddedPostgres.close()
    }

    @Test
    fun `setting roles uses the repository's database and not the default one`() {
        runBlocking {
            whileAnotherDatabaseIsTheDefault { repository.setUserRoles("sanxei", setOf(Role.ADMIN)) }
            assertEquals(listOf(Role.ADMIN), repository.getUserRoles("sanxei"))
        }
    }
}
