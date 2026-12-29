package acceptance.steps

import acceptance.ScenarioVariables
import acceptance.SharedInfrastructure
import com.kos.registrations.repository.RegistrationsDatabaseRepository
import io.cucumber.java.en.Then
import io.cucumber.java.en.When
import io.ktor.client.request.*
import io.ktor.http.*
import kotlinx.coroutines.runBlocking
import kotlin.test.assertEquals

class RegistrationsSteps(private val scenarioVariables: ScenarioVariables) {

    private val client = SharedInfrastructure.client
    private val registrationsRepository = RegistrationsDatabaseRepository(SharedInfrastructure.db)

    private lateinit var linkToken: String

    @When("they request a registration for {string}")
    fun requestRegistration(email: String) {
        scenarioVariables.response = runBlocking {
            client.post("/api/registrations") {
                scenarioVariables.token?.let { bearerAuth(it) }
                contentType(ContentType.Application.Json)
                setBody("""{"email": "$email"}""")
            }
        }
    }

    @When("they approve the registrations of {string}")
    fun approveRegistrations(emails: String) = review("approvals", emails)

    @When("they reject the registrations of {string}")
    fun rejectRegistrations(emails: String) = review("rejections", emails)

    private fun review(action: String, emails: String) {
        scenarioVariables.response = runBlocking {
            val ids = registrationsRepository.state().filter { it.email in emails.split(", ") }.map { it.id }
            client.post("/api/registrations/$action") {
                scenarioVariables.token?.let { bearerAuth(it) }
                contentType(ContentType.Application.Json)
                setBody("""{"ids": [${ids.joinToString { "\"$it\"" }}]}""")
            }
        }
    }

    @When("the registrations subscription processes pending events")
    fun processPendingRegistrations() {
        runBlocking { SharedInfrastructure.subscriptions.registrations.processPendingEvents() }
    }

    @Then("{string} receives an email with the link")
    fun receivesTheLink(email: String) {
        val received = SharedInfrastructure.subscriptions.emailSender.sent.last { it.to == email }
        linkToken = received.body.substringAfter("https://alcaland.test/registro#token=").lines().first()
    }

    @When("they complete the registration as {string} with password {string}")
    fun completeRegistration(userName: String, password: String) {
        scenarioVariables.response = runBlocking {
            client.post("/api/registrations/completion") {
                scenarioVariables.token?.let { bearerAuth(it) }
                contentType(ContentType.Application.Json)
                setBody("""{"token": "$linkToken", "userName": "$userName", "password": "$password"}""")
            }
        }
    }

    @Then("the approved registrations are {string}")
    fun approvedRegistrationsAre(emails: String) {
        val approved = runBlocking { registrationsRepository.state() }.filter { it.link != null }
        assertEquals(emails.split(", ").toSet(), approved.map { it.email }.toSet())
    }

    @Then("the requested registrations are {string}")
    fun requestedRegistrationsAre(emails: String) {
        assertEquals(emails.split(", "), runBlocking { registrationsRepository.state() }.map { it.email })
    }
}
