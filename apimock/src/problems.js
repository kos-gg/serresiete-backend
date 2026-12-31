// Errors answered as application/problem+json, mirroring ControllerError.toProblem() and StatusPages.
class ProblemError extends Error {
  constructor(status, code, title, detail) {
    super(title);
    this.status = status;
    this.code = code;
    this.title = title;
    this.detail = detail;
  }
}

const p = (status, code, title) => (detail) => new ProblemError(status, code, title, detail);

const Problems = {
  notFound: (id) => new ProblemError(404, 'NOT_FOUND', 'Resource not found', id),
  notAuthenticated: p(401, 'NOT_AUTHENTICATED', 'Not authenticated'),
  forbidden: p(403, 'FORBIDDEN', 'Not enough permissions'),
  notPublished: p(400, 'VIEW_NOT_PUBLISHED', 'View not published'),
  tooManyViews: p(400, 'TOO_MANY_VIEWS', 'Too many views'),
  guildViewNotFollowable: p(400, 'GUILD_VIEW_NOT_FOLLOWABLE', "Guild views can't be followed"),
  tooManyFollowedViews: p(400, 'TOO_MANY_FOLLOWED_VIEWS', 'Too many followed views'),
  guildViewNotInvitable: p(400, 'GUILD_VIEW_NOT_INVITABLE', 'Guild views are joined without invitation'),
  invitationNotValid: p(404, 'INVITATION_NOT_VALID', 'Invitation expired, already used or unknown'),
  viewNotFollowed: (viewId) => new ProblemError(404, 'VIEW_NOT_FOLLOWED', 'View not followed', viewId),
  extraArgumentsWrongType: p(400, 'EXTRA_ARGUMENTS_WRONG_TYPE', 'Wrong extra arguments type'),
  tooManyEntities: p(400, 'TOO_MANY_ENTITIES', 'Too many entities in a view'),
  badRequest: (detail) => new ProblemError(400, 'BAD_REQUEST', 'Bad request', detail),
  guildViewMoreThanOneEntity: p(400, 'GUILD_VIEW_MORE_THAN_ONE_ENTITY', 'Guild views must have only 1 entity'),
  guildViewMustBePublished: p(400, 'GUILD_VIEW_MUST_BE_PUBLISHED', 'Guild views must be published'),
  alreadyViewOwner: (viewId) => new ProblemError(409, 'ALREADY_VIEW_OWNER', "Already an owner of the view", viewId),
  guildViewNotEditable: p(400, 'GUILD_VIEW_NOT_EDITABLE', "Guild views can't be renamed or have their entities changed"),
  guildSurnameNotAllowed: p(400, 'GUILD_SURNAME_NOT_ALLOWED', 'Guilds are identified by name only, surname is not allowed'),
  entitiesDoNotMatchGame: p(400, 'ENTITIES_DO_NOT_MATCH_GAME', "Entities don't match the view's game"),
  invalidRegion: p(400, 'INVALID_REGION', 'Region must be one of eu, us, kr, tw'),
  aliasTooLong: p(400, 'ALIAS_TOO_LONG', 'Alias must be at most 48 characters'),
  missingSurname: p(400, 'MISSING_SURNAME', 'WoW Forever characters must have a surname'),
  missingMode: p(400, 'MISSING_MODE', 'WoW Classic characters must have a mode'),
  classicModeRequired: p(400, 'CLASSIC_MODE_REQUIRED', 'WoW Classic views require wow_classic extra arguments with a mode'),
  invalidQueryParameter: (param, value, allowed) =>
    new ProblemError(400, 'INVALID_QUERY_PARAMETER', 'Invalid query parameter',
      `invalid query param[${param}]: ${value}` + (allowed ? `\nallowed values: [${allowed.join(', ')}]` : '')),
  cantDeleteYourself: p(400, 'CANT_DELETE_YOURSELF', "Can't delete your own credentials"),
  cantFeatureView: p(403, 'CANT_FEATURE_VIEW', 'Not enough permissions to feature a view'),
  userWithoutRoles: p(403, 'USER_WITHOUT_ROLES', 'User does not have sufficient roles'),
  entityInUse: (views) => new ProblemError(409, 'ENTITY_IN_USE', 'Entity is used by views',
    `used by ${views} view${views === 1 ? '' : 's'}`),
  entityAlreadySyncing: p(409, 'ENTITY_ALREADY_SYNCING', 'The entity is already being synced'),
  tooManyEntitySyncs: p(503, 'TOO_MANY_ENTITY_SYNCS', 'Too many entities are being synced, try again in a moment'),
  entityWithoutData: p(404, 'ENTITY_WITHOUT_DATA', 'The entity exists but has no data'),
  notAServiceAccount: p(400, 'NOT_A_SERVICE_ACCOUNT', 'Not a service account'),
  serviceAccountWithPassword: p(400, 'SERVICE_ACCOUNT_WITH_PASSWORD', "Service accounts can't have a password"),
  passwordRequired: p(400, 'PASSWORD_REQUIRED', 'Password required'),
  invalidUserName: p(400, 'INVALID_USER_NAME', 'User name must have letters, numbers and single hyphens between them, and at most 39 characters'),
  wrongPassword: p(400, 'WRONG_PASSWORD', 'Wrong password'),
  invalidPassword: p(400, 'INVALID_PASSWORD', 'Password must have 8 characters with a number and a lowercase letter, or 15 of any kind, and at most 72 bytes'),
  commonPassword: p(400, 'COMMON_PASSWORD', 'Password too common'),
  userAlreadyExists: p(409, 'USER_ALREADY_EXISTS', 'User already exists'),
  subscriptionNotFailed: p(409, 'SUBSCRIPTION_NOT_FAILED', 'Subscription is not failed'),
  subscriptionEventMismatch: p(409, 'SUBSCRIPTION_EVENT_MISMATCH', 'The subscription is not stopped at that event'),
  invalidEmail: p(400, 'INVALID_EMAIL', 'Invalid email'),
  tooManyRegistrations: p(503, 'TOO_MANY_REGISTRATIONS', 'No more registrations are accepted for now'),
  registrationLinkNotValid: p(404, 'REGISTRATION_LINK_NOT_VALID', 'Registration link expired, already used or unknown'),
  passwordResetLinkNotValid: p(404, 'PASSWORD_RESET_LINK_NOT_VALID', 'Password reset link expired, already used or unknown'),
  emailAlreadyRegistered: p(409, 'EMAIL_ALREADY_REGISTERED', 'The email already has an account'),
  thirdPartyUnavailable: p(503, 'THIRD_PARTY_UNAVAILABLE', 'A third party service is unavailable'),
  // Exceptions mapped by StatusPages (e.g. a body that can't be deserialized).
  malformedBody: p(400, 'BAD_REQUEST', 'Bad Request'),
  unsupportedMediaType: p(415, 'UNSUPPORTED_MEDIA_TYPE', 'Unsupported Media Type'),
  internal: p(500, 'INTERNAL_ERROR', 'Internal error'),
};

const sendProblem = (res, error) => {
  const body = { status: error.status, code: error.code, title: error.title };
  if (error.detail !== undefined && error.detail !== null) body.detail = error.detail;
  res.status(error.status).type('application/problem+json').send(JSON.stringify(body));
};

module.exports = { ProblemError, Problems, sendProblem };
