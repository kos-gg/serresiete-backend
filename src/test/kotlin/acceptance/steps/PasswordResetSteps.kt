package acceptance.steps

import acceptance.ScenarioVariables
import acceptance.SharedInfrastructure
import com.kos.common.ioTransaction
import com.kos.credentials.repository.CredentialsDatabaseRepository.Users
import com.kos.passwordresets.repository.PasswordResetsDatabaseRepository
import io.cucumber.java.en.Given
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.test.assertEquals

class PasswordResetSteps(private val scenarioVariables: ScenarioVariables) {

    private val client = SharedInfrastructure.client
    private val passwordResetsRepository = PasswordResetsDatabaseRepository(SharedInfrastructure.db)

    private val linkStart = "https://alcaland.test/reset#token="
    private val emailSender = SharedInfrastructure.subscriptions.emailSender
    private val sentByOtherScenarios = emailSender.sent.size
    private lateinit var linkToken: String

    @Given("the email of {string} is {string}")
    fun emailOfUserIs(userName: String, email: String) {
        runBlocking {
            ioTransaction(SharedInfrastructure.db) { Users.update({ Users.userName eq userName }) { it[Users.email] = email } }
        }
    }

    @When("they request a password reset for {string}")
    fun requestPasswordReset(email: String) {
        scenarioVariables.response = runBlocking {
            client.post("/api/credentials/password-reset") {
                scenarioVariables.token?.let { bearerAuth(it) }
                contentType(ContentType.Application.Json)
                setBody("""{"email": "$email"}""")
            }
        }
    }

    @Then("a password reset is pending for {string}")
    fun passwordResetIsPendingFor(userName: String) {
        assertEquals(listOf(userName), runBlocking { passwordResetsRepository.state() }.map { it.userName })
    }

    @Then("no password reset is pending")
    fun noPasswordResetIsPending() {
        assertEquals(listOf(), runBlocking { passwordResetsRepository.state() })
    }

    @When("the password resets subscription processes pending events")
    fun processPendingPasswordResets() {
        runBlocking { SharedInfrastructure.subscriptions.passwordResets.processPendingEvents() }
    }

    @Then("{string} receives {int} email(s) with the link to reset the password")
    fun receivesTheLink(email: String, amount: Int) {
        val received = emailSender.sent.drop(sentByOtherScenarios).filter { it.to == email }
        assertEquals(amount, received.count { linkStart in it.body })
        linkToken = received.last().body.substringAfter(linkStart).lines().first()
    }

    @When("they reset the password to {string}")
    fun resetPassword(password: String) {
        scenarioVariables.response = runBlocking {
            client.post("/api/credentials/password-reset/completion") {
                scenarioVariables.token?.let { bearerAuth(it) }
                contentType(ContentType.Application.Json)
                setBody("""{"token": "$linkToken", "password": "$password"}""")
            }
        }
    }
}
