package acceptance

import com.kos.common.JWTConfig
import io.ktor.client.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.testing.*
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import kotlinx.coroutines.runBlocking
import org.flywaydb.core.Flyway
import org.jetbrains.exposed.v1.jdbc.Database
import java.util.*

object SharedInfrastructure {

    val postgres: EmbeddedPostgres = EmbeddedPostgres.start()
    val db: Database = Database.connect(postgres.postgresDatabase)
    val jwtConfig = JWTConfig(issuer = "test-issuer", secret = "test-secret-at-least-32-chars!!")

    private val flyway: Flyway = Flyway.configure()
        .locations("db/migration/test")
        .dataSource(postgres.postgresDatabase)
        .cleanDisabled(false)
        .load()

    private val startedApplication: StartedApplication = startApplication(db, jwtConfig)
    val subscriptions: TestSubscriptions = startedApplication.subscriptions
    val client: HttpClient = startedApplication.client

    fun resetDatabase() {
        flyway.clean()
        flyway.migrate()
    }
}

private class StartedApplication(val client: HttpClient, val subscriptions: TestSubscriptions)

// Ktor loads the module on another thread, so it must not touch SharedInfrastructure while that object initializes.
private fun startApplication(db: Database, jwtConfig: JWTConfig): StartedApplication {
    lateinit var subscriptions: TestSubscriptions
    val app = TestApplication {
        application { subscriptions = testModule(db, jwtConfig) }
    }
    val client = runBlocking {
        app.start()
        app.createClient {
            install(ContentNegotiation) { json() }
            // Every scenario shares the application, so without an IP of its own each request would add to the same limit.
            defaultRequest { header("Fly-Client-IP", UUID.randomUUID().toString()) }
        }
    }
    return StartedApplication(client, subscriptions)
}
