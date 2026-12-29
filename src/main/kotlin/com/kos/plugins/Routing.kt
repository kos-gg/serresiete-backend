package com.kos.plugins

import com.kos.activities.ActivitiesController
import com.kos.activities.activitiesRouting
import com.kos.auth.AuthController
import com.kos.auth.authRouting
import com.kos.credentials.CredentialsController
import com.kos.credentials.credentialsRouting
import com.kos.entities.EntitiesController
import com.kos.entities.entitiesRouting
import com.kos.eventsourcing.events.SkippedEventsController
import com.kos.eventsourcing.events.skippedEventsRouting
import com.kos.eventsourcing.subscriptions.EventSubscriptionController
import com.kos.eventsourcing.subscriptions.subscriptionsRouting
import com.kos.operations.OperationsController
import com.kos.operations.operationsRouting
import com.kos.passwordresets.PasswordResetsController
import com.kos.passwordresets.passwordResetsRouting
import com.kos.registrations.RegistrationsController
import com.kos.registrations.registrationsRouting
import com.kos.roles.RolesController
import com.kos.roles.rolesRouting
import com.kos.sources.SourcesController
import com.kos.sources.sourcesRouting
import com.kos.tasks.TasksController
import com.kos.tasks.tasksRouting
import com.kos.views.ViewsController
import com.kos.views.viewsRouting
import io.ktor.server.application.*
import io.ktor.server.plugins.ratelimit.*
import io.ktor.server.plugins.swagger.*
import io.ktor.server.routing.*

fun Application.configureRouting(
    activitiesController: ActivitiesController,
    authController: AuthController,
    credentialsController: CredentialsController,
    rolesController: RolesController,
    viewsController: ViewsController,
    tasksController: TasksController,
    eventSubscriptionController: EventSubscriptionController,
    skippedEventsController: SkippedEventsController,
    entitiesController: EntitiesController,
    sourcesController: SourcesController,
    operationsController: OperationsController,
    registrationsController: RegistrationsController,
    passwordResetsController: PasswordResetsController
) {

    routing {
        swaggerUI(path = "swagger", swaggerFile = "openapi/documentation.yaml")
        rateLimit {
            route("/api") {
                viewsRouting(viewsController)
                authRouting(authController)
                rolesRouting(rolesController)
                activitiesRouting(activitiesController)
                credentialsRouting(credentialsController)
                tasksRouting(tasksController)
                subscriptionsRouting(eventSubscriptionController)
                skippedEventsRouting(skippedEventsController)
                entitiesRouting(entitiesController)
                sourcesRouting(sourcesController)
                operationsRouting(operationsController)
                registrationsRouting(registrationsController)
                passwordResetsRouting(passwordResetsController)
            }
        }
    }
}
