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

    @Then("the requested registrations are {string}")
    fun requestedRegistrationsAre(emails: String) {
        assertEquals(emails.split(", "), runBlocking { registrationsRepository.state() }.map { it.email })
    }
}
