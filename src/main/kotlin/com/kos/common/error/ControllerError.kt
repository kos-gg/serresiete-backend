package com.kos.common.error

import com.kos.common._fold
import io.ktor.http.*
import io.ktor.server.application.*

sealed interface ControllerError
data object CantFeatureView : ControllerError
data object NotAuthorized : ControllerError
data class NotEnoughPermissions(val user: String) : ControllerError
data class CantDeleteYourself(val user: String, val userToRemove: String) : ControllerError
data object ThirdPartyUnavailable : ControllerError
data class UserAlreadyExists(val userName: String) : ControllerError
data class NotAServiceAccount(val user: String) : ControllerError
data object ServiceAccountWithPassword : ControllerError
data object PasswordRequired : ControllerError
data object InvalidPassword : ControllerError
data object CommonPassword : ControllerError
data object WrongPassword : ControllerError
data object InvalidUserName : ControllerError
data object InvalidEmail : ControllerError
data object TooManyRegistrations : ControllerError
data object RegistrationLinkNotValid : ControllerError
data object PasswordResetLinkNotValid : ControllerError
data object EmailAlreadyRegistered : ControllerError
data class EntityInUse(val views: Int) : ControllerError
data class SubscriptionNotFailed(val name: String) : ControllerError
data class SubscriptionEventMismatch(val name: String) : ControllerError
data class NotFound(val id: String) : ControllerError {
    fun error(): String = "Not found $id"
}

class BadRequest(val problem: String) : ControllerError
class InvalidQueryParameter(param: String, value: String, allowed: List<String>?) : ControllerError {
    private val baseMessage = "invalid query param[$param]: $value"
    val message: String = allowed._fold({ baseMessage }, { "$baseMessage\nallowed values: $it" })
}

class InvalidTaskType(val type: String) : IllegalArgumentException("Invalid task type: $type")
class InvalidGameType(val type: String) : IllegalArgumentException("Invalid game type: $type")

class NotPublished(val id: String) : ControllerError
data object GuildViewNotFollowable : ControllerError
data object TooMuchFollowedViews : ControllerError
data class ViewNotFollowed(val viewId: String) : ControllerError
data object GuildViewNotInvitable : ControllerError
data object InvitationNotValid : ControllerError

sealed interface SyncEntityError : ControllerError
data object EntityAlreadySyncing : SyncEntityError
data object TooManyEntitySyncs : SyncEntityError
data class EntityWithoutData(val name: String) : SyncEntityError

sealed interface CreateViewError : ControllerError
sealed interface EditViewError : ControllerError
sealed interface ViewEntitiesError : CreateViewError, EditViewError

data object TooMuchViews : CreateViewError
data object ExtraArgumentsWrongType : CreateViewError
data object GuildViewMoreThanOneEntity : CreateViewError
data object GuildSurnameNotAllowed : CreateViewError
data object ClassicModeRequired : CreateViewError
data object GuildViewMustBePublished : CreateViewError, EditViewError
data class AlreadyViewOwner(val viewId: String) : CreateViewError
data object GuildViewNotEditable : EditViewError
data object TooMuchEntities : ViewEntitiesError
data object UserWithoutRoles : ViewEntitiesError
data object EntitiesDoNotMatchGame : ViewEntitiesError
data object InvalidRegion : ViewEntitiesError
data object MissingSurname : ViewEntitiesError
data object MissingMode : ViewEntitiesError
data object AliasTooLong : ViewEntitiesError

//TODO: this is growing too large
fun ControllerError.toProblem(): Problem =
    when (this) {
        is NotFound -> Problem(HttpStatusCode.NotFound, "NOT_FOUND", "Resource not found", id)
        is NotAuthorized -> Problem(HttpStatusCode.Unauthorized, "NOT_AUTHENTICATED", "Not authenticated")
        is NotEnoughPermissions -> Problem(HttpStatusCode.Forbidden, "FORBIDDEN", "Not enough permissions")
        is NotPublished -> Problem(HttpStatusCode.BadRequest, "VIEW_NOT_PUBLISHED", "View not published")
        is TooMuchViews -> Problem(HttpStatusCode.BadRequest, "TOO_MANY_VIEWS", "Too many views")
        is GuildViewNotFollowable ->
            Problem(HttpStatusCode.BadRequest, "GUILD_VIEW_NOT_FOLLOWABLE", "Guild views can't be followed")

        is TooMuchFollowedViews ->
            Problem(HttpStatusCode.BadRequest, "TOO_MANY_FOLLOWED_VIEWS", "Too many followed views")

        is ViewNotFollowed -> Problem(HttpStatusCode.NotFound, "VIEW_NOT_FOLLOWED", "View not followed", viewId)
        is GuildViewNotInvitable ->
            Problem(HttpStatusCode.BadRequest, "GUILD_VIEW_NOT_INVITABLE", "Guild views are joined without invitation")

        is InvitationNotValid ->
            Problem(HttpStatusCode.NotFound, "INVITATION_NOT_VALID", "Invitation expired, already used or unknown")

        is ExtraArgumentsWrongType ->
            Problem(HttpStatusCode.BadRequest, "EXTRA_ARGUMENTS_WRONG_TYPE", "Wrong extra arguments type")

        is TooMuchEntities -> Problem(HttpStatusCode.BadRequest, "TOO_MANY_ENTITIES", "Too many entities in a view")
        is BadRequest -> Problem(HttpStatusCode.BadRequest, "BAD_REQUEST", "Bad request", problem)
        is GuildViewMoreThanOneEntity ->
            Problem(HttpStatusCode.BadRequest, "GUILD_VIEW_MORE_THAN_ONE_ENTITY", "Guild views must have only 1 entity")

        is ClassicModeRequired ->
            Problem(
                HttpStatusCode.BadRequest,
                "CLASSIC_MODE_REQUIRED",
                "WoW Classic views require wow_classic extra arguments with a mode"
            )

        is GuildSurnameNotAllowed ->
            Problem(
                HttpStatusCode.BadRequest,
                "GUILD_SURNAME_NOT_ALLOWED",
                "Guilds are identified by name only, surname is not allowed"
            )

        is GuildViewMustBePublished ->
            Problem(HttpStatusCode.BadRequest, "GUILD_VIEW_MUST_BE_PUBLISHED", "Guild views must be published")

        is GuildViewNotEditable ->
            Problem(
                HttpStatusCode.BadRequest,
                "GUILD_VIEW_NOT_EDITABLE",
                "Guild views can't be renamed or have their entities changed"
            )

        is AlreadyViewOwner ->
            Problem(HttpStatusCode.Conflict, "ALREADY_VIEW_OWNER", "Already an owner of the view", viewId)

        is EntitiesDoNotMatchGame ->
            Problem(HttpStatusCode.BadRequest, "ENTITIES_DO_NOT_MATCH_GAME", "Entities don't match the view's game")

        is InvalidRegion ->
            Problem(HttpStatusCode.BadRequest, "INVALID_REGION", "Region must be one of eu, us, kr, tw")

        is MissingSurname ->
            Problem(HttpStatusCode.BadRequest, "MISSING_SURNAME", "WoW Forever characters must have a surname")

        is MissingMode ->
            Problem(HttpStatusCode.BadRequest, "MISSING_MODE", "WoW Classic characters must have a mode")

        is AliasTooLong ->
            Problem(HttpStatusCode.BadRequest, "ALIAS_TOO_LONG", "Alias must be at most 48 characters")

        is InvalidQueryParameter ->
            Problem(HttpStatusCode.BadRequest, "INVALID_QUERY_PARAMETER", "Invalid query parameter", message)

        is CantDeleteYourself ->
            Problem(HttpStatusCode.BadRequest, "CANT_DELETE_YOURSELF", "Can't delete your own credentials")

        is CantFeatureView ->
            Problem(HttpStatusCode.Forbidden, "CANT_FEATURE_VIEW", "Not enough permissions to feature a view")

        is UserWithoutRoles -> Problem(
            HttpStatusCode.Forbidden,
            "USER_WITHOUT_ROLES",
            "User does not have sufficient roles"
        )

        is UserAlreadyExists -> Problem(HttpStatusCode.Conflict, "USER_ALREADY_EXISTS", "User already exists")
        is NotAServiceAccount ->
            Problem(HttpStatusCode.BadRequest, "NOT_A_SERVICE_ACCOUNT", "Not a service account", user)

        is ServiceAccountWithPassword ->
            Problem(
                HttpStatusCode.BadRequest,
                "SERVICE_ACCOUNT_WITH_PASSWORD",
                "Service accounts can't have a password"
            )

        is PasswordRequired -> Problem(HttpStatusCode.BadRequest, "PASSWORD_REQUIRED", "Password required")
        is InvalidUserName ->
            Problem(
                HttpStatusCode.BadRequest,
                "INVALID_USER_NAME",
                "User name must have letters, numbers and single hyphens between them, and at most 39 characters"
            )

        is InvalidPassword ->
            Problem(
                HttpStatusCode.BadRequest,
                "INVALID_PASSWORD",
                "Password must have 8 characters with a number and a lowercase letter, or 15 of any kind, and at most 72 bytes"
            )

        is CommonPassword -> Problem(HttpStatusCode.BadRequest, "COMMON_PASSWORD", "Password too common")
        is WrongPassword -> Problem(HttpStatusCode.BadRequest, "WRONG_PASSWORD", "Wrong password")
        is InvalidEmail -> Problem(HttpStatusCode.BadRequest, "INVALID_EMAIL", "Invalid email")
        is TooManyRegistrations ->
            Problem(
                HttpStatusCode.ServiceUnavailable,
                "TOO_MANY_REGISTRATIONS",
                "No more registrations are accepted for now"
            )

        is RegistrationLinkNotValid ->
            Problem(
                HttpStatusCode.NotFound,
                "REGISTRATION_LINK_NOT_VALID",
                "Registration link expired, already used or unknown"
            )

        is PasswordResetLinkNotValid ->
            Problem(
                HttpStatusCode.NotFound,
                "PASSWORD_RESET_LINK_NOT_VALID",
                "Password reset link expired, already used or unknown"
            )

        is EmailAlreadyRegistered ->
            Problem(HttpStatusCode.Conflict, "EMAIL_ALREADY_REGISTERED", "The email already has an account")

        is EntityInUse ->
            Problem(
                HttpStatusCode.Conflict,
                "ENTITY_IN_USE",
                "Entity is used by views",
                "used by $views view${if (views == 1) "" else "s"}"
            )

        is EntityAlreadySyncing ->
            Problem(HttpStatusCode.Conflict, "ENTITY_ALREADY_SYNCING", "The entity is already being synced")

        is TooManyEntitySyncs ->
            Problem(
                HttpStatusCode.ServiceUnavailable,
                "TOO_MANY_ENTITY_SYNCS",
                "Too many entities are being synced, try again in a moment"
            )

        is EntityWithoutData ->
            Problem(HttpStatusCode.NotFound, "ENTITY_WITHOUT_DATA", "The entity exists but has no data", name)

        is SubscriptionNotFailed ->
            Problem(HttpStatusCode.Conflict, "SUBSCRIPTION_NOT_FAILED", "Subscription is not failed", name)

        is SubscriptionEventMismatch ->
            Problem(
                HttpStatusCode.Conflict,
                "SUBSCRIPTION_EVENT_MISMATCH",
                "The subscription is not stopped at that event",
                name
            )

        is ThirdPartyUnavailable ->
            Problem(
                HttpStatusCode.ServiceUnavailable,
                "THIRD_PARTY_UNAVAILABLE",
                "A third party service is unavailable"
            )
    }

suspend fun ApplicationCall.respondWithHandledError(error: ControllerError) =
    respondProblem(error.toProblem())
