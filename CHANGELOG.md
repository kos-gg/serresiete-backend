# Changelog

## [10.15.0] - 31-12-2026

### Added

- **Search of WoW Forever characters**: `GET /api/entities/search` also takes `game=wow_forever`, and answers the `name`,
  `surname` and `region` of each character. In `name=sanxei ta`, the first word is the start of the name and the second
  the start of the surname.
- **Summary of each character found**: `GET /api/entities/search` also answers the `type` of each character and a
  `summary` of its latest saved data, or `null` if it has none or it can't be read: `class` and `score` for WoW, and
  `characterClass`, `level` and `ruleset` for WoW Forever.
- **Sync of WoW Forever characters**: `POST /api/entities/sync` also takes `WOW_FOREVER`. It answers `400`
  `MISSING_SURNAME` without a surname, and `404` `ENTITY_WITHOUT_DATA` if a saved character is no longer in Blizzard.

## [10.14.1] - 31-12-2026

### Fixed

- **WoW Forever characters with the same Blizzard id in two regions**: they are now two characters. Before, the second
  one was taken for the first, or couldn't be saved.

## [10.14.0] - 31-12-2026

### Added

- **Data of an entity**: `GET /api/entities/data` takes the same parameters as `GET /api/entities` and answers the saved
  `data` with its `lastSyncedAt`, or `404` if there is none. It never starts a sync. It needs the `search entity`
  activity.
- **Search by name**: `GET /api/entities/search?game=wow&name=` answers in `records` up to 10 saved characters whose name
  starts with `name`, shortest first, with their `name`, `region` and `realm`. It takes at least 2 letters, only
  supports WoW retail for now and needs the `search entity` activity. Each IP can make 120 searches per minute
  (`ENTITY_SEARCHES_PER_MINUTE`).
- **Sync of an entity**: `POST /api/entities/sync` takes an `entity` and its `game`, syncs it before answering and
  returns the same as `GET /api/entities/data`. Data under 15 minutes old is returned as it is. Only supports WoW retail
  for now, needs the `search entity` activity and shares the limit of `SYNC_TRIGGERS_PER_MINUTE`. It fails with:

  | Status | Code | When |
  |---|---|---|
  | `404` | `NOT_FOUND` | Blizzard doesn't know the character |
  | `404` | `ENTITY_WITHOUT_DATA` | The character exists, but Raider.IO doesn't know it |
  | `409` | `ENTITY_ALREADY_SYNCING` | Someone else is syncing it right now |
  | `503` | `TOO_MANY_ENTITY_SYNCS` | The machine is syncing 5 entities (`MAX_SIMULTANEOUS_ENTITY_SYNCS`) and none ended in 5 seconds |
  | `503` | `THIRD_PARTY_UNAVAILABLE` | Blizzard or Raider.IO failed |

  A character that changed its name is renamed instead of being saved twice.

### Fixed

- **Characters without an active spec**: Raider.IO sends no spec for some WoW characters, which failed every sync of
  theirs. They are now synced with an empty `spec`.

## [10.13.0] - 29-12-2026

### Added

- **Common passwords**: a new password can't be one of the 25,000 most used that follow the rules, like `password1`. It
  answers `400` `COMMON_PASSWORD` wherever a password is set. Passwords already in use keep working.
- **Size of a request**: a body over 1 MB answers `413` `PAYLOAD_TOO_LARGE`, or `400` if the request didn't say its
  size.

### Fixed

- **Login times**: a login takes the same whether or not the account exists, so the time doesn't tell which ones do.
- **Password reset links**: changing the password of an account, by its user or an admin, stops the link it had.

## [10.12.0] - 29-12-2026

### Added

- **Email of an account**: `GET /api/credentials/{user}` answers its `email` too, `null` if it has none. The list of
  `GET /api/credentials` still leaves it out.
- **Changing your own password**: `POST /api/credentials/password-change` takes the `currentPassword` and the
  `newPassword` of whoever is logged in, and closes their sessions: they can't be renewed, but an access token already
  issued works until it expires, at most 15 minutes. It answers `400` `WRONG_PASSWORD` if the current one isn't right,
  and shares the limit of `LOGINS_PER_MINUTE` with the logins. It needs the new `change own password` activity, granted
  to `user` and `admin`.

## [10.11.0] - 29-12-2026

### Added

- **Asking to reset a password**: `POST /api/credentials/password-reset` takes the `email` of the account of whoever
  forgot it. It always answers `202`, and does nothing if no account with a password has that email or it asked less
  than 15 minutes ago. It needs the new `request password reset` activity, granted to `service`, and
  `PASSWORD_RESETS_PER_MINUTE` limits it per IP, 5 by default. The new `password-resets` subscription emails a link, valid
  for an hour, to the page in `PASSWORD_RESET_URL`. Without it, or without the Gmail account, the subscription fails and
  sends the links of the last hour once they are set.
- **Resetting the password**: `POST /api/credentials/password-reset/completion` takes the link's `token` and the new
  `password`, and closes the sessions of the account. The link works once, but still does after a rejected password. It
  answers `404` `PASSWORD_RESET_LINK_NOT_VALID` otherwise. It needs the new `complete password reset` activity, granted
  to `service`.

## [10.10.0] - 27-12-2026

### Added

- **Requesting an account**: `POST /api/registrations` stores the `email` of someone who wants an account, for an admin
  to review. It needs the new `request registration` activity, granted to `service`: activities travel in the token, so
  the service account needs a new one after deploying. It answers `202` whether or not that email was already there,
  and `503` `TOO_MANY_REGISTRATIONS` once there are 100. `REGISTRATIONS_PER_MINUTE` limits it per IP, 5 by default.
- **Reviewing the requested accounts**: `GET /api/registrations` lists them, and `POST /api/registrations/approvals` and
  `/rejections` approve or delete the ones in `ids`, one or several. Approving answers `202` with an
  operation for each and emails its link, valid for a week; approving again sends a new one that replaces it. Granted to
  `admin` with the new `get registrations` and `manage registrations` activities.
- **Emails**: the links are sent from a Gmail account by the new `registrations` subscription, which needs `GMAIL_USER`,
  `GMAIL_APP_PASSWORD` and `REGISTRATION_URL`, the page the link opens. Without them the subscription fails and sends
  the links once they are set.
- **Creating the account**: `POST /api/registrations/completion` takes the link's `token`, a `userName` and a `password`
  and creates an account with the `user` role and the requested email. The link works once, but still does after a taken
  user name or a rejected password. It answers `404` `REGISTRATION_LINK_NOT_VALID` otherwise. It needs the new
  `complete registration` activity, granted to `service`.

### Changed

- **Password rules**: new passwords need 8 characters with a number and a lowercase letter, or 15 of any kind, and at
  most 72 bytes. `POST`, `PUT` and `PATCH /api/credentials` answer `400` `INVALID_PASSWORD` otherwise. Current passwords
  keep working.
- **User name rules**: new user names have letters, numbers and single hyphens between them, and at most 39 characters.
  `POST /api/credentials` answers `400` `INVALID_USER_NAME` otherwise.
- **User names ignore their case**: they are stored in lowercase, and `POST /api/auth` and `/api/credentials/{user}`
  accept them in any case.

## [10.9.1] - 27-12-2026

### Fixed

- **Pending views of a deleted user**: a view whose creation, or a join whose processing, was still pending when the
  user was deleted now ends as a failed operation instead of leaving the view to whoever takes that name later.
- **Login of a user being deleted**: `POST /api/auth` answers `401` if the user is deleted while they log in, instead of
  storing a refresh token that whoever holds it could use once the name is taken again.

## [10.9.0] - 26-12-2026

### Changed

- **Changing a password closes the user's sessions**: `PUT` and `PATCH /api/credentials/{user}` with a `password` revoke
  the user's refresh tokens. Access tokens already issued work until they expire, 15 minutes at most.
- **Deleting a user deletes what they had**: `DELETE /api/credentials/{user}` also removes their roles and tokens, deletes
  the views only they own and takes them out of the shared ones.

## [10.8.1] - 26-12-2026

### Changed

- **Failed logins are logged**: each `401` of `POST /api/auth` logs the username and the client's IP.

## [10.8.0] - 24-12-2026

### Changed

- **One token per service account**: `POST /api/credentials/{user}/tokens` now stores the token it creates and revokes
  the previous ones of that account, which answer `401` from then on. A non-expiring token that isn't stored answers
  `401` too, so each service account needs a new token after deploying this version.

## [10.7.0] - 24-12-2026

### Added

- **Owners sync their views**: the new activity `run view sync task`, given to `user`, lets `POST /api/tasks` run
  `CACHE_GAME_VIEW_DATA_TASK` and no other task. It ends in `ERROR` when they don't own the view. `run task` still syncs
  any view.

### Changed

- **The service role no longer runs tasks**: it loses `run task`. Service tokens issued before keep it until the JWT
  secret is rotated.
- **One sync of a view at a time**: `CACHE_GAME_VIEW_DATA_TASK` takes a lease on the view while it syncs it, so
  simultaneous syncs of the same view end in `WARNING` with `retryAfter`.
- **Failed syncs have a cooldown too**: a sync with errors now updates the view's `lastSyncedAt`. Before, a view with one
  failing entity could be synced again and again.

## [10.6.0] - 23-12-2026

### Added

- **Lower limits per IP for the costly endpoints**: within the general limit of 300 requests per minute, each IP has a
  lower one for each of these groups. Over it, the group answers `429 TOO_MANY_REQUESTS` and the rest of the API keeps
  working. Each limit can be changed with its environment variable:

  | Endpoints | Requests per minute | Variable |
  |---|---|---|
  | `POST /api/auth` | 10 | `LOGINS_PER_MINUTE` |
  | `GET /api/entities`, `POST /api/entities/exists`, `POST /api/entities/exists/guild`, `POST /api/entities/groups/exists` | 30 | `EXTERNAL_LOOKUPS_PER_MINUTE` |
  | `POST /api/tasks`, `POST /api/views`, `PUT /api/views/{id}`, `PATCH /api/views/{id}` | 20 | `SYNC_TRIGGERS_PER_MINUTE` |
  | `GET /api/views/{id}/data`, `GET /api/views/{id}/cached-data` | 120 | `VIEW_DATA_PER_MINUTE` |

## [10.5.0] - 23-12-2026

### Added

- **Request limit per IP**: each IP can make 300 requests per minute to the whole API. Over it, any endpoint answers
  `429 TOO_MANY_REQUESTS` with the seconds to wait in `Retry-After`. The limit can be changed with the
  `REQUESTS_PER_MINUTE` environment variable. IPv6 addresses are counted by their `/64` network.

## [10.3.0] - 21-12-2026

### Added

- **The game of a view in its data**: `GET /api/views/{id}/data` and `GET /api/views/{id}/cached-data` carry the
  view's `game` (`WOW`, `LOL`, `WOW_CLASSIC`, `WOW_FOREVER`...), as `GET /api/views` does, so whoever opens a link to a
  view they don't own knows which game it is of.

## [10.2.1] - 18-12-2026

### Changed

- **Lighter syncs on the database**: the WoW, WoW Classic and LoL syncs read only the newest cached record of each
  character instead of its whole history.

## [10.2.0] - 18-12-2026

### Changed

- **Short view ids**: new views get an id of 8 letters and digits (for example `aB3xK9pQ`) instead of a UUID, so their
  links are short. `GET /api/views/{id}` and the rest of the endpoints work the same with the new ids.

### Migration

- `V1797300000__Short_view_ids`: gives every existing view a new short id, in every table that points to it
  (`view_entities`, `wow_guilds`, `view_owners`, `view_followers` and `view_invitations`, whose foreign keys now
  cascade on update), and empties `events` and `skipped_events`, which carried the old ids. Links with the old ids
  stop working, the history of operations is lost and the operations in progress when it runs are not processed:
  deploy with no pending events and with a backup of the database. It can't be undone by redeploying the previous
  version.

## [10.1.0] - 18-12-2026

### Added

- **The mode of a view in its data**: `GET /api/views/{id}/data` and `GET /api/views/{id}/cached-data` carry the
  view's `extraArguments`, as `GET /api/views` does, so whoever can see a WoW Classic view knows whether it is of Era
  or Hardcore without being one of its owners. It's left out for views that have none.

### Changed

- **Permissions before the view is looked up**: `GET /api/views/{id}`, `GET /api/views/{id}/data`,
  `GET /api/views/{id}/cached-data` and `DELETE /api/views/{id}` answer `403` to a user without the permission for
  them, even when the view doesn't exist or isn't published. They used to answer `404` or `VIEW_NOT_PUBLISHED`
  first, telling that user whether the view existed.

## [10.0.0] - 17-12-2026

### Changed (breaking — requires frontend update)

- **Both talent specs of WoW Forever characters**: WoW Forever data answers `talentGroups` instead of `talents`, one
  `{ "active": true|false, "specializations": [...] }` per spec the character has (Blizzard returns both in the same
  call, so the sync makes no extra requests). `specializations` has the same shape `talents` had. Characters cached
  before this version fetch their details again on their next sync, even if they haven't logged in.

## [9.2.0] - 14-12-2026

### Added

- **Invite to a view**: `POST /api/views/{id}/invitations` by one of the view's owners answers `{ token, expiresAt }`.
  The token lasts an hour and works once. Only published views that aren't of a guild can be shared this way;
  otherwise it answers `400 VIEW_NOT_PUBLISHED` or `400 GUILD_VIEW_NOT_INVITABLE`. The pending invitations of an owner
  stop working when they leave the view.
- **Accept an invitation**: `POST /api/views/{id}/invitations/accept` with `{ "token": "..." }` adds the user as one
  more owner of the view and answers the same `Operation` as joining a guild view. The view counts towards the user's
  maximum number of views. It answers `404 INVITATION_NOT_VALID` (expired, already used or unknown),
  `409 ALREADY_VIEW_OWNER` or `400 TOO_MANY_VIEWS`; the last two don't use up the invitation.
- **`invitedBy` in the join events**: `viewOwnerToBeJoined` and `viewOwnerJoined` carry who invited the user. It's
  left out when they joined a guild view.

### Changed

- **Deleting a view is leaving it**: `DELETE /api/views/{id}` by one of its owners now removes them from the owners for
  every view, as it already did for guild views; the view is deleted when its last owner leaves. For a view with a
  single owner the result is the same as before, but the `type` of the operation is `VIEW_OWNER_TO_BE_LEFT` instead of
  `VIEW_TO_BE_DELETED`. Someone who deletes it without being an owner (`deleteAnyView`) still deletes it for every
  owner.
- **Becoming an owner stops following**: a user who follows a view and becomes one of its owners no longer follows it.

## [9.1.0] - 14-12-2026

### Added

- **Follow views**: `PUT /api/views/{id}/follow` and `DELETE /api/views/{id}/follow` follow and unfollow a view, and
  `GET /api/views?followed=true` lists the views the user follows, with the same response, filters and pagination as
  `GET /api/views`. Both writes answer `204` and take effect right away, with no operation to poll. Following a view
  again also answers `204`; unfollowing one that isn't followed answers `404 VIEW_NOT_FOLLOWED`.
- **What can be followed**: published views of other users that aren't of a guild, up to 10 per game for the `user`
  role. Otherwise following answers `404 NOT_FOUND`, `400 GUILD_VIEW_NOT_FOLLOWABLE`, `400 VIEW_NOT_PUBLISHED`,
  `409 ALREADY_VIEW_OWNER` or `400 TOO_MANY_FOLLOWED_VIEWS`. Followed views don't count towards the maximum number of
  views. A view isn't listed while it's unpublished, and its followers lose it when it's deleted.
- **`follow views` activity**: needed by the three of them and granted to the `admin` and `user` roles. Access tokens
  issued before the deploy don't have it: they get `403` until they are refreshed.
- **`group` in the data of a view**: `GET /api/views/{id}/data` and `GET /api/views/{id}/cached-data` answer in
  `group` the guild the view tracks, with the same fields as in `POST /api/entities/groups/exists`, or `null` when it
  isn't a guild view. Someone with the link of a guild view can join it by sending that guild to `POST /api/views`, as
  before.

### Changed

- **`ALREADY_VIEW_OWNER` title**: now "Already an owner of the view", since it isn't only about guild views anymore.

## [9.0.0] - 13-12-2026

### Changed (breaking — requires frontend update)

- **Views have owners**: a view can have several owners. Every view response (`GET /api/views`, `GET /api/views/{id}`
  and the lists of own views) answers `owners: ["..."]` instead of `owner: "..."`. Existing views keep their owner as
  their only owner, and any of a view's owners can see, edit and delete it as its owner could before, except guild
  views, which nobody edits and whose owners leave them instead of deleting them (below).
- **Joining a guild view**: `POST /api/views` of a guild that already has a view no longer answers `409`
  `GUILD_ALREADY_TRACKED`: it adds the user as one more owner of that view and answers the same `Operation` as a
  creation, with `resourceId` the id of the existing view. Joining counts towards the user's maximum number of views
  (`400 TOO_MANY_VIEWS`), and someone who already owns that view gets `409 ALREADY_VIEW_OWNER` with its id in
  `detail`.
- **Leaving a guild view**: `DELETE /api/views/{id}` of a guild view by one of its owners removes them from the owners;
  the view is deleted when its last owner leaves. Someone who deletes it without being an owner (`deleteAnyView`) still
  deletes it for every owner.
- **Guild views can't be edited**: `PUT /api/views/{id}` of a guild view, and `PATCH /api/views/{id}` of a guild view
  with `name` or `entities`, answer `400 GUILD_VIEW_NOT_EDITABLE`, whoever sends them (also with `editAnyView`). The
  roster comes from the guild and the name stays the one the view was created with. `PATCH` can still change
  `featured`.
- **Operations viewer**: `viewToBeDeleted` and `viewDeleted` events carry `owners` (the owners of the view when it was
  deleted) instead of `owner`; events stored before show no `owners`. New event types `viewOwnerToBeJoined`,
  `viewOwnerJoined`, `viewOwnerToBeLeft` and `viewOwnerLeft`; an operation completes on `viewOwnerJoined` or
  `viewOwnerLeft`.

### Migration

- `V1797000000__View_owners`: moves `views.owner` into a new `view_owners` table and drops the column. It can't be
  undone by redeploying the previous version: deploy the frontends right after the backend.

## [8.6.0] - 10-12-2026

### Added

- **WoW Classic guild existence**: `POST /api/entities/exists/guild` accepts an optional `mode` (`ANNIVERSARY`, `ERA` or
  `ERA_HARDCORE`) and checks `WOW_CLASSIC` guilds, which need `realm` and that `mode`; without it they still answer
  `400`. `WOW` and `WOW_FOREVER` guilds answer `400` if `mode` is sent. A WoW Classic `guild` in the response carries
  its
  `mode`.
- **`POST /api/entities/groups/exists`**: checks whether a group (today, a WoW guild) exists and which view tracks it.
  It takes the same body as `/api/entities/exists/guild` with `game` required, and answers
  `{ "group": ..., "viewId": ... }`. `/api/entities/exists/guild` keeps answering as before until the frontend moves to
  the new endpoint.

### Deprecated

- `POST /api/entities/exists/guild`: use `POST /api/entities/groups/exists`, which answers the same under `group`
  instead of `guild`. It will be removed once the frontend has moved.

### Changed

- **WoW Classic guilds are tracked per mode**: a guild is only one view per game *and mode*, so `POST /api/views` of a
  WoW Classic guild view no longer answers `409` `GUILD_ALREADY_TRACKED` when the guild only has a view in another mode.

### Migration

- `V1796900000`: `wow_guilds` gets a `mode` column (`DEFAULT` outside WoW Classic, the view's mode for WoW Classic
  guilds) and its primary key becomes `(blizzard_id, game, mode)`.

## [8.5.0] - 09-12-2026

### Changed

- **One view per guild**: a guild can only have one view per game. `POST /api/views` of a guild view (`WOW`,
  `WOW_FOREVER` or `WOW_CLASSIC` with `isGuild: true`) whose guild already has a view answers `409`
  `GUILD_ALREADY_TRACKED`, with the id of that view in `detail`, whoever owns it. WoW Classic guilds are matched
  regardless of the mode. Deleting the view frees the guild.
- **Guild views are always published**: `POST /api/views`, `PUT /api/views/{id}` and `PATCH /api/views/{id}` of a guild
  view with `published: false` answer `400` `GUILD_VIEW_MUST_BE_PUBLISHED`. Existing guild views are published by the
  migration.
- `POST /api/entities/exists/guild` also returns `viewId`: the id of the view that tracks the guild, or `null`.
- A new guild view always resolves its roster from Blizzard; it no longer copies the members of another view of the
  same guild.
- **Guild update warnings say "group"**: when `updateWowGuilds`, `updateWowClassicGuilds` or `updateWowForeverGuilds`
  can't update a guild, the task warning reads `Couldn't update group <name> (<region>/<realm>)` instead of
  `Couldn't update guild ...`.
- Internal: guilds are modelled as groups, handled by a new `GroupsService` instead of `EntitiesService`, so other
  games can add their own groups. Searching an entity (`getOrSync`) moved from `DataCacheService` to `EntitiesService`.

### Migration

- `V1796833840`: `wow_guilds` primary key becomes `(blizzard_id, game)`. It fails if a guild is tracked by more than
  one view of the same game, so check that before deploying.

## [8.4.4] - 09-12-2026

### Changed

- **WoW Forever guild views only track characters of level 10 or above**: Blizzard has no profile for characters below
  level 10, so they are no longer added from the guild roster. Characters below level 10 already in a WoW Forever guild
  view leave it on the next `updateWowForeverGuilds` run and join again once they reach level 10.

## [8.4.3] - 08-12-2026

### Changed

- **WoW Forever item levels are remembered across syncs**: an item level Blizzard doesn't send is looked up in the
  database first and only asked to Wowhead when no character has worn that item before. A character synced for the
  first time no longer asks Wowhead for items other characters already wear.

## [8.4.2] - 04-12-2026

### Fixed

- **LoL entities update after a restart**: the daily `updateLolEntitiesTask` computed its first run after a restart
  with a one week period, so it could wait up to a week to run again. It now waits what is left of its day.

## [8.4.1] - 04-12-2026

### Fixed

- **Unknown role answers `404`**: `GET /api/roles/{role}` and `PUT /api/roles/{role}` with a role that doesn't exist
  answer `404` `NOT_FOUND` instead of `500` `INTERNAL_ERROR`.

## [8.4.0] - 02-12-2026

### Added

- **Character appearance in view data**: each WoW Classic (era, hardcore and anniversary) and WoW Forever character in
  `data` of `GET /api/views/{id}/data` and `GET /api/views/{id}/cached-data` has `appearance`, what a 3D model viewer
  needs to render it, or `null`/absent when it isn't known yet:
    - `raceId`: Blizzard's playable race id. The gender is the existing `gender`.
    - `customizations`: list of `{ optionId, choiceId }` (skin color, face, hair...).
    - `items`: list of `{ itemId, slot }` for every equipped item that shows on the model, with Blizzard's `slot`
      (`HEAD`, `SHOULDER`, `MAIN_HAND`...). Neck, rings and trinkets are left out.

  When the appearance can't be fetched the last known one is kept.

## [8.3.0] - 01-12-2026

### Added

- **Alias in view data**: each item in `data` of `GET /api/views/{id}/data` and `GET /api/views/{id}/cached-data`
  has `alias` (string or `null`), the alias of that entity in that view. Everything else is unchanged.

### Changed

- **Entity aliases are trimmed and bounded**: in `POST /api/views`, `PUT /api/views/{id}` and `PATCH /api/views/{id}`
  each entity's `alias` is trimmed and a blank one is stored as no alias. An alias longer than 48 characters after
  trimming answers `400` `ALIAS_TOO_LONG`.

## [8.2.0] - 01-12-2026

### Changed

- **Subscriptions stop on unexpected failures**: an event that fails unexpectedly, or takes longer than 4 minutes, no
  longer gets an `operationFailed` and skipped. The subscription stops at it as `FAILED`, keeping its `version` at the
  last processed event and the error in `lastError`, and its operation stays in progress. A failed subscription retries
  the event by itself every 5 minutes; a retry that succeeds clears `lastError` and carries on. Expected failures (a
  guild that Blizzard doesn't know) still save an `operationFailed` and move on.
- **`GET /api/subscriptions`**: each subscription also has `pendingEvents` (events after its `version`) and `nextEvent`
  (`version`, `operationId`, `aggregateRoot`, `eventType` and `timestamp` of the first of them, or `null`).
  `lastError` is always present and `null` unless the subscription is `FAILED`.

### Added

- **Retry and skip failed subscriptions**: with the new `manage event subscriptions` activity (admin only):
    - `POST /api/subscriptions/{name}/retry` makes a failed subscription retry its failed event now.
    - `POST /api/subscriptions/{name}/skip` with `{ "version": <nextEvent version> }` fails that event's operation with
      `Skipped manually by <user>: <lastError>` and moves the subscription past it.
    - Both answer `204`; `404` for an unknown subscription, `409 SUBSCRIPTION_NOT_FAILED` when it isn't `FAILED`, and
      skip answers `409 SUBSCRIPTION_EVENT_MISMATCH` when it isn't stopped at that version and `400` without a version.

## [8.1.0] - 01-12-2026

### Added

- **Service account tokens**: `POST /api/credentials/{user}/tokens` returns `201 { "token" }` with a non-expiring
  access token for a service account, carrying the activities of its roles. Needs the new `create credential tokens`
  activity (admin only). Tokens aren't stored. Answers `404 NOT_FOUND` for an unknown user and
  `400 NOT_A_SERVICE_ACCOUNT` for a user without the `SERVICE` role.

### Changed

- **Service accounts have no password**: an account has the `SERVICE` role if and only if it has no password, and
  existing service accounts lose theirs. In `POST /api/credentials` and `PUT /api/credentials/{user}` the `password` is
  optional: sending one with the `SERVICE` role answers `400 SERVICE_ACCOUNT_WITH_PASSWORD`, omitting it without that
  role answers `400 PASSWORD_REQUIRED`. `PATCH /api/credentials/{user}` applies the same rules to the resulting roles;
  adding `SERVICE` clears the password, removing it needs a new password.
- **Service accounts can't log in**: `POST /api/auth` answers `401` for them; admins create their tokens with the
  endpoint above instead. Tokens already issued to service accounts keep working.

## [8.0.0] - 01-12-2026

### Changed (breaking — requires frontend update)

- **`GET /api/tasks` is paged and filters by status**: the response is now
  `{ "metadata": { "totalCount" }, "records": [...] }`
  instead of a bare array, newest first (`inserted` descending, then `id`). New query params: `status`, a
  comma-separated list of `pending`, `successful`, `error` and `warning` (tasks matching any of them; an unknown or
  empty value answers `400 INVALID_QUERY_PARAMETER`), `page`/`limit` and `include=metadata` for `totalCount`, like
  `GET /api/operations`. Without `limit` every task is returned. `type` and the task JSON are unchanged.

## [7.15.0] - 01-12-2026

### Removed

- **`specializations.wowHeadEmbeddedTalents` in WoW Classic data**: the Wowhead talent calculator code came from
  Raider.IO, which no longer returns it for Era Hardcore characters. The sync no longer calls Raider.IO for classic
  characters; clients build the calculator code from `specializations.specializations[].talents` (Wowhead's talent
  ids and ranks).

## [7.14.1] - 01-12-2026

### Fixed

- **Bounded dynamic cache**: the in-memory cache used while syncing LoL matches and WoW Forever icons and item levels
  now holds at most 10,000 entries and evicts the least recently used one when full, instead of growing without limit.

## [7.14.0] - 01-12-2026

### Added

- **Operations viewer**: with the new `get operations` activity (admin only):
    - `GET /api/operations` lists operations newest first with their `owner`, `aggregateRoot`, `type` (first event),
      `status`, `startedAt`, `lastEventAt` and `eventCount`. Filters: `owner`, `aggregateRoot` (prefix, e.g. `/views/`)
      and `operationId`; paged with `page`/`limit` and `include=metadata` for `totalCount`, like `GET /api/views`.
    - `GET /api/operations/{id}/events` returns the operation's events in version order with their `timestamp`,
      `causedBy` and `data` (as a JSON object); `404` when the operation has no events.
- **`causedBy` on events**: an event emitted by a subscription, or an `operationFailed` saved for a failed or
  unreadable event, records the version of the event that caused it. Events created by user requests have none.

## [7.13.0] - 01-12-2026

### Fixed

- **Logout revokes refresh tokens**: `POST /api/auth/refresh` now only accepts refresh tokens issued by `POST /api/auth`
  that haven't been revoked. `DELETE /api/auth` revokes every refresh token of the user, so after logging out (on any
  device) refreshing answers `401` and the session ends when its access token expires.
- **Non-expiring tokens only for service users**: an access token without expiration answers `401` unless its user
  has the `SERVICE` role.

## [7.12.0] - 01-12-2026

### Removed

- **MoP Classic**: the `PROGRESSION` WoW Classic mode is gone, together with its Blizzard readers and its
  `wow_classic_mop` cached data. WoW Classic modes are `ANNIVERSARY`, `ERA` and `ERA_HARDCORE`; sending
  `PROGRESSION` is rejected like any unknown mode. No stored entity, view or cached data used it.

## [7.11.0] - 01-12-2026

### Added

- **`WARNING` task status**: a task that ran but couldn't do all of its work is now `WARNING` instead of `ERROR`,
  with the same `error` (`arguments`, `detail`) shown to callers with `get task errors`:
    - a `cacheGameViewDataTask` skipped because the view was synced recently (keeps its `retryAfter`),
    - a cache or update task where some entities or guilds failed to sync,
    - a task still running when the instance shut down.

  `ERROR` is left for tasks that crashed or got invalid arguments (missing `viewId`, unknown view).

## [7.10.0] - 30-11-2026

### Added

- **WoW Classic game modes**: `WowClassicMode` is one of `PROGRESSION` (MoP Classic today), `ANNIVERSARY` (TBC),
  `ERA` (Classic Era, including Seasonal realms) or `ERA_HARDCORE`. Blizzard doesn't tell which mode a character is
  in (realm slugs repeat across modes and Hardcore realms are no longer marked), so the user picks it per view:
    - A `WOW_CLASSIC` view requires `extraArguments: { "type": "wow_classic", "mode": "ERA", "isGuild": false }`
      (`isGuild` defaults to `false`); without it, or with the `wow` type, creating the view answers
      `400 CLASSIC_MODE_REQUIRED`. Guild views keep the one-entity and no-surname rules. The mode can't be changed
      afterwards, and `GET /api/views` / `GET /api/views/{id}` return it in `extraArguments`. `WOW` and `WOW_FOREVER`
      views keep `{ "type": "wow", "isGuild": ... }`.
    - A WoW Classic entity belongs to a mode: the same name, realm and region in another mode is a different entity.
      WoW Classic entities have a `mode` in JSON (absent for retail WoW and WoW Forever, which are `DEFAULT`; `DEFAULT`
      is never a valid WoW Classic mode). The characters of a view are resolved and stored in the view's mode, whatever
      mode is sent with them. Stored WoW, WoW Classic and WoW Forever entities always have a `blizzardId`.
    - `GET /api/entities?game=wow_classic` requires a `mode` query parameter; without a valid one it answers
      `400 BAD_REQUEST`. `POST /api/entities/exists` with game `WOW_CLASSIC` requires each entity's own `mode`
      (`{"type": "wow", ..., "mode": "ERA"}`); an entity without a WoW Classic mode answers `400 MISSING_MODE`.

### Changed

- **WoW Hardcore is now WoW Classic**: the game is `WOW_CLASSIC` in JSON (was `WOW_HC`) and `wow_classic` in the
  `game` query parameter (was `wow_hc`), cached data has type `wow_classic` (was `wow_hc`), and the task types are
  `CACHE_WOW_CLASSIC_DATA_TASK` / `cacheWowClassicDataTask` (was `CACHE_WOW_HC_DATA_TASK` / `cacheWowHcDataTask`) and
  `UPDATE_WOW_CLASSIC_GUILDS` / `updateWowClassicGuilds` (was `UPDATE_WOW_HARDCORE_GUILDS` /
  `updateWowHardcoreGuilds`). The old names are no longer accepted. Behaviour is unchanged.

### Fixed

- **WoW Classic calls to Blizzard work again**: they all answered `403`, because they used namespaces without region
  (`profile-classic1x`, `dynamic-classic1x`, `static-classic`) and some hardcoded `eu`. Every call now uses the
  namespace of the entity's mode and its region (`profile-classic1x-eu`, `static-classicann-us`,
  `profile-classic-kr`...), item and item media included; the local items database is still the fallback for items.
- **Hardcore rules, only in `ERA_HARDCORE`**: a Hardcore character is its Blizzard id, and death is final. The sync
  asks Blizzard's `/status` of the character's name before its profile: a ghost profile stores that last full
  snapshot with `isDead: true`; a name that now answers another id or `is_valid: false` (deleted, maybe re-created by
  someone else), or that answers `404` on both `/status` and the profile (died and transferred, or deleted), copies
  the newest data with `isDead: true`. A `404` on only one of them, or any other error, is a failed sync retried
  later. Dead characters are never synced again and stay in their views; entities are no longer deleted (one without
  any data to mark as dead is left as is). Characters are no longer filtered by their realm's category, the mode
  decides; in the other modes a character Blizzard doesn't find is a failed sync that keeps its entity and its data.
- **Two Hardcore characters can share a name**: adding a character to an `ERA_HARDCORE` view, searching it or
  updating a guild resolves it by its profile's id, reusing the entity with that id (renamed if needed) or creating a
  new one, never by name alone, so a dead character keeps its entity while a new one takes its name. A character
  request with a `blizzardId` of a tracked Hardcore character keeps that character without asking Blizzard.
- **WoW Classic guild views follow their roster like retail ones**: members are identified by their Blizzard id,
  renamed members are updated, and members that left the roster leave the view, except dead `ERA_HARDCORE` members,
  which stay.
- **MoP Classic characters sync**: `PROGRESSION` characters have their own Blizzard readers and are cached with type
  `wow_classic_mop`: the character's profile, avatar and items like WoW Classic data (no `isDead` nor
  `isSelfFound`), MoP `stats` (attributes, health and resource, attack and spell power, crit, haste and mastery,
  dodge, parry, block, armor, bonus armor, weapons) and `talents` (`activeSpecialization`, and each specialization
  with its chosen talents and its glyphs). Socket bonuses, which Blizzard sends without text, are left out of the
  enchantments, and a character without specializations has none. WoW Classic data of the other modes is unchanged.

### Deploy notes

- Migration `V1795000000__Rename_wow_hardcore_to_wow_classic.sql` renames `wow_hardcore_entities` to
  `wow_classic_entities` and rewrites the stored names: `wow_hc` to `wow_classic` in `views.game`, `data_cache.game`
  and `wow_guilds.game`, the `wow_hc` type in `data_cache.data`, the task types in `tasks.type`, `"game":"WOW_HC"` in
  `events.data` and `skipped_events.data`, and the subscription `sync-wow-hc` to `sync-wow-classic` (keeping its
  position; its lease is dropped).
- The Fly secret `WOW_HC_SYNC_BUDGET` must be recreated as `WOW_CLASSIC_SYNC_BUDGET` with the same value
  (`WOW_HC_SYNC_CONCURRENCY` is now `WOW_CLASSIC_SYNC_CONCURRENCY` too, if set).
- Clients (backoffice, o7gg) must use the new names.
- Migration `V1795100000__Add_mode_to_wow_classic_entities.sql` adds the required `mode` column to
  `wow_classic_entities` (existing rows, none in production, become `ERA_HARDCORE`), makes the unique constraint `uchc`
  `(blizzard_id, mode)` instead of `(blizzard_id)`, and gives every existing `wow_classic` view the extra arguments
  `{"type":"wow_classic","mode":"ERA_HARDCORE","isGuild":...}`, keeping its `isGuild`.
- Migration `V1795200000__Wow_classic_entities_blizzard_id_not_null.sql` makes `wow_classic_entities.blizzard_id`
  `not null` (it was nullable in production, with no rows).
- Clients (backoffice, o7gg) must send the mode when creating WoW Classic views, searching WoW Classic entities and
  checking whether they exist.

## [7.9.0] - 30-11-2026

### Added

- **Admins can see the events the subscriptions skipped**: `GET /api/skipped-events` lists, newest version first, the
  events that could not be deserialized as
  `{ version, operationId, aggregateRoot, owner, eventType, data, reason, skippedAt }` (`owner` is who started the
  operation, `data` is the payload as it was stored, `reason` the deserialization error). New activity
  `get skipped events` (granted to `admin`); without it the endpoint answers `403 FORBIDDEN`.

### Changed

- **The backend can run on more than one instance**: a new `leases` table gives one instance at a time each event
  subscription (renewed on every event, expiring after 5 minutes if the instance dies) and each run of a scheduled
  task. A scheduled task runs once per period across instances, checking the `tasks` table, and never while another
  run of it is in progress. Instances identify themselves by `FLY_MACHINE_ID`, so a restarted machine gets its
  leases back right away; on shutdown they are released.
- **Subscriptions react to new events right away**: they read events in batches of 100 and are woken up as soon as
  any instance saves an event (Postgres `LISTEN/NOTIFY` on channel `new_events`, over a connection of its own outside
  the pool), instead of waiting up to 10s. While an instance can't listen it retries every 5s and its subscriptions
  keep polling every 10s; when it listens again it wakes them up for the events saved meanwhile.
- **Event cleanup only waits for the subscriptions the application runs**: a row left behind by a removed
  subscription no longer keeps every event forever.
- **Event and task timestamps are stored as `timestamptz`** instead of text compared as strings.
- **Events record who started their operation in a new, required `owner` column**, instead of encoding it in
  `aggregate_root` as
  `/credentials/{owner}`. `aggregate_root` is now what the event is about: `/views/{id}` for view operations and
  `/entity/{id}` for entity syncs. `GET /api/operations/{id}` finds the caller's own operations by `owner`, so the
  syncs started by `GET /api/entities` (owned by the caller) can now be followed by their owner, not only by callers
  with `get any operation status`.

### Fixed

- **Characters that couldn't be checked no longer vanish silently from a view**: when creating, editing or patching a
  view, new characters the third party couldn't check (still failing after the client retries) are left out as before,
  but the completed operation now lists them in `uncheckedEntities` (same shape as `unchecked` in
  `POST /api/entities/exists`) on `GET /api/operations/{id}`. The key is omitted when there are none.
- **An unreadable event no longer blocks every subscription behind it**: it is skipped, recorded once in the new
  `skipped_events` table and its operation is marked as failed, so `GET /api/operations/{id}` answers `FAILED`
  (without `error`) instead of staying `PENDING`.
- **Subscriptions could miss events saved concurrently**: an event could become visible after a higher version had
  already been processed, and the subscription's checkpoint moved past it. Events are now written one at a time, in
  version order.
- **Shutting down no longer loses work in progress**: once an event is processed, its emitted event and the
  subscription checkpoint are saved even if the instance is stopping, and shutdown waits (up to 2s) for them. Tasks
  still running when the instance stops are marked `ERROR` with detail
  `Interrupted: the instance shut down before the task finished` instead of staying `PENDING` forever, and a scheduled
  task whose last run was interrupted runs again as soon as the instance starts instead of waiting for its period.

### Deploy notes

- Migration `V1794700000__Events_operation_id_index.sql` adds an index on `events.operation_id`.
- Migration `V1794700001__Events_owner.sql` adds `events.owner`, fills it from the `/credentials/{owner}` aggregate
  roots of the stored events and attributes the stored entity syncs (`/entity/{id}`) to `service`, then makes it
  `not null`. Only `admin` and `service` could start those syncs, and both can see any operation.
- Migration `V1794800000__Create_skipped_events_table.sql` creates `skipped_events`.
- Migration `V1794800001__Get_skipped_events.sql` creates `get skipped events` and grants it to `admin`.
- Migration `V1794900000__Timestamps_with_time_zone.sql` turns `events.timestamp` and `tasks.inserted` into
  `timestamptz`.
- Migration `V1794900001__Create_leases_table.sql` creates `leases`.
- Migration `V1794900002__Drop_events_aggregate_root_index.sql` drops the unused index on `events.aggregate_root`.
- Each instance now holds one more database connection (the event listener). Supabase's session pooler allows 15
  clients, so with two machines `POSTGRES_MAX_POOL_SIZE` is set to `6` (2 × 6 pooled + 2 listeners = 14).

## [7.8.0] - 29-11-2026

### Added

- **Admins can see why a task failed**: `GET /api/tasks` and `GET /api/tasks/{id}` include `error` with `arguments`
  (the task arguments, `null` when it had none) and `detail` (the failure message or stack trace) when the task failed
  and the caller has the new activity `get task errors` (granted to `admin`). Otherwise the `error` key is omitted.
  This reverts, for admins, the decision of 97789e3 to keep task diagnostics internal.

### Deploy notes

- Migration `V1794600000__Get_task_errors.sql` creates `get task errors` and grants it to `admin`.

## [7.7.0] - 29-11-2026

### Added

- **Admins can delete tracked entities**: `DELETE /entities/{game}/{id}` deletes an entity no view uses, together with
  its cached data for that game, and answers `204 No Content`.
- An entity used by at least one view answers `409 ENTITY_IN_USE` with detail `used by N view(s)`. An unknown `game`
  answers `400 INVALID_QUERY_PARAMETER`; a non numeric `id` or an entity that doesn't exist for that game answers
  `404 NOT_FOUND`.
- New activity `delete any entity` (granted to `admin`). Without it the endpoint answers `403 FORBIDDEN`.

### Deploy notes

- Migration `V1794500000__Delete_any_entity.sql` creates `delete any entity` and grants it to `admin`.

## [7.6.0] - 29-11-2026

### Added

- **Admins can list tracked entities**: `GET /entities/tracked?game=wow` returns every tracked entity of a game as
  `{ entity, lastCachedAt, views }`. `lastCachedAt` is the time of its latest cached data (omitted if it was never
  cached) and `views` is how many views of that game include it. Never cached entities come first, then the oldest
  cache first, ties by entity id.
- Optional `name` (case-insensitive substring), `page`, `limit` and `include=metadata` (adds `metadata.totalCount`,
  counted after the name filter). A missing or unknown `game` answers `400 INVALID_QUERY_PARAMETER`.
- New activity `get any entities` (granted to `admin`). Without it the endpoint answers `403 FORBIDDEN`.

### Deploy notes

- Migration `V1794400000__Get_any_entities.sql` creates `get any entities` and grants it to `admin`.

## [7.5.0] - 29-11-2026

### Added

- **Users can read the status of their own operations**: the `user` role can call `GET /operations/{id}`, so the
  backoffice shows view create/edit/patch/delete progress in real time.
- `FAILED` operations include `error` with the failure message. The stack trace stays internal.

### Changed

- `GET /operations/{id}` only returns operations started by the caller. Operations started by someone else answer
  `404 NOT_FOUND`, unless the caller has the new activity `get any operation status` (granted to `admin` and
  `service`).

### Deploy notes

- Migration `V1794300000__User_get_operation_status.sql` grants `get operation status` to `user`.
- Migration `V1794300001__Get_any_operation_status.sql` creates `get any operation status` and grants it to `admin`
  and `service`.

## [7.4.0] - 15-11-2026

### Added

- **WoW Forever cached data has professions**: new field `professions` with `primaries` and `secondaries`, each a list
  of `{ id, name, skillPoints, maxSkillPoints, icon }`, from Blizzard's
  `/profile/wow/character/{name}-{surname}/professions`.
  Known recipes are not stored.
- Professions follow the rules of the other details: fetched only when the character logged out since the last sync,
  kept from the previous cached data if the call fails, and `null` for characters cached before this version until
  their next logout.
- Profession icons are stored in `wow_forever_media` under the new kind `PROFESSION` and only requested from Blizzard
  (`/data/wow/media/profession/{id}`, namespace `static-forever-{region}`) the first time a profession is seen.

### Deploy notes

- No migration. Each Forever character that logged out makes one more Blizzard call per sync.

## [7.3.0] - 14-11-2026

### Added

- **WoW Forever guild views**: create a view with `"extraArguments": { "type": "wow", "isGuild": true }` and a single
  entity `{ "type": "wow_forever", "name": "TSALAB", "region": "eu" }` (no surname, no realm). Every member of the
  Blizzard roster is tracked, with no level filter and no size cap. A second view of an already tracked guild reuses
  its members.
- New daily task `updateWowForeverGuilds`: adds members who joined, removes members who left and renames members
  matched by Blizzard id.
- `POST /entities/exists/guild` accepts `game` (default `WOW`, so retail calls don't change). With `WOW_FOREVER` the
  guild is checked by name and region only.
- New errors: `400 GUILD_SURNAME_NOT_ALLOWED` (the guild of a guild view has a surname) and `400 MISSING_SURNAME` (a
  Forever character without surname).
- WoW Forever data carries `pvp: { "honorableKills": 12, "rank": 3 }` from Blizzard's pvp summary. It may be missing
  until the character's next logout.

### Changed

- The `guild` in the `/entities/exists/guild` response carries a `type`: `"wow"` (with `realm`) or `"wow_forever"`
  (without `realm`). It answers `400 BAD_REQUEST` for `WOW` without realm, `WOW_FOREVER` with realm, and `WOW_HC` /
  `LOL`.
- Retail guild members are matched by Blizzard id, at view creation and in the daily update: a member who renamed or
  changed realm is reused and updated in place instead of duplicated.
- WoW Forever sync only fetches a character's details (equipment, talents, statistics, avatar, pvp) when its
  `lastLogin` changed since the last sync; otherwise it reuses the cached ones.

### Fixed

- The retail guild update now adds a member who joined the guild while already tracked by another view.
- Guild names and realms are URL-encoded in Blizzard requests.

### Deploy notes

- Migration `V1794100000` makes `wow_guilds.realm` nullable.
- Migration `V1794200000` makes `wow_entities.blizzard_id` not null. It fails if any row has no blizzard id, so
  `select count(*) from wow_entities where blizzard_id is null` must return 0 before deploying.

## [7.2.0] - 09-11-2026

### Added

- **WoW Forever cached data has equipment, talents, statistics and avatar**: new fields `items` (same shape as WOW_HC
  items, with `icon`), `talents` (active specialization group: `[{ name, points, talents: [{ name, spellId, rank,
  description, icon }] }]`), `stats` (same shape as WOW_HC stats) and `avatar` (Blizzard's `avatar-sd`).
- Only the profile is required. If equipment, specializations, statistics or avatar fail, the character is still
  cached, keeping that part from its previous cached data (or `null` if there is none).
- Item and talent icons are stored in a new global table `wow_forever_media` and only requested from Blizzard
  (`/data/wow/media/item|spell/{id}`, namespace `static-forever-{region}`) the first time an id is seen. Within a sync,
  characters sharing an icon wait for a single request. An icon that can't be fetched stays `null` and is retried in
  the next sync.

### Changed

- `stats.resistances.holy` is now optional and `stats.resistances.frost` was added: WOW_HC returns `holy` and no
  `frost`, WoW Forever returns `frost` and no `holy`. The WOW_HC JSON is unchanged.

### Deploy notes

- Migration `V1794000000` creates `wow_forever_media`.
- Each Forever character now makes 5 Blizzard calls per sync (profile, equipment, specializations, statistics,
  avatar) plus icons not yet in the table.

## [7.1.0] - 06-11-2026

### Added

- **New game: WoW Forever** (`WOW_FOREVER`, `"wow_forever"` in requests). A character is identified by `name` +
  `surname` + `region` (no realm), e.g. `{ "type": "wow_forever", "name": "Daxan", "surname": "Windfury",
  "region": "eu" }`. Views, `POST /entities/exists` and entity search accept it.
- Forever characters are resolved and synced from Blizzard's profile API (`/profile/wow/character/{name}-{surname}`,
  namespace `profile-forever-{region}`). The cached data has the profile only: level, item levels, class, race, gender,
  faction, guild, experience, ruleset and last login. No avatar and no guilds yet.
- New task `cacheWowForeverDataTask`, every 2 hours, and a new event subscription `sync-wow-forever`.

### Changed

- **Region is validated at the API boundary**: WOW, WOW_HC and WOW_FOREVER entities must have region `eu`, `us`, `kr`
  or `tw` (case-insensitive). Creating, editing or patching a view with any other region answers `400 INVALID_REGION`.
  `POST /entities/exists`, guild checks and entity search reject it too. Before, the region went straight into the
  Blizzard host name.
- **The view limit is per game**: an owner can have `maxNumberOfViews` views (2 for `USER`) of *each* game, instead of
  that many in total. `TOO_MANY_VIEWS` now means too many views of the requested game. As before, the limit is only
  checked on creation.

### Deploy notes

- Migration `V1793960000` creates `wow_forever_entities` and the `sync-wow-forever` subscription.
- Optional env vars: `WOW_FOREVER_SYNC_CONCURRENCY` (default 10) and `WOW_FOREVER_SYNC_BUDGET` (default 2000).

## [7.0.1] - 03-11-2026

### Changed

- **Third-party clients are configured with Ktor plugins**: each client (RaiderIO, Blizzard, Riot) gets its own
  `HttpClient` with `HttpRequestRetry`, a rate-limit plugin and `HttpTimeout` (8s per attempt), plus Blizzard's bearer
  `Auth` and RaiderIO's `access_key`. The custom `Retry` and the per-endpoint throttling and retry wrappers are gone.
- **Retry policy is the same for every client**: server errors (5xx), 429, network errors and request timeouts are
  retried (3 retries, 1.2s apart); other 4xx are not. RaiderIO `cutoff` is never retried. Each retry logs one INFO line
  with the URL (`access_key` masked) and the cause.
- **Blizzard token is refreshed on 401**: it is requested once and renewed when Blizzard answers 401, then the request
  is
  repeated. Before, expiry was never detected under continuous traffic, and concurrent requests could each refresh it.
  If the token can't be obtained the call fails as a 401 and logs a warning.
- Rate limiters count every attempt, including retries, and are named after their provider (`blizzardRateLimiter`,
  `riotPerSecondRateLimiter`, `riotPerTwoMinutesRateLimiter`, `raiderIoRateLimiter`), so a rate-limit timeout in the
  logs says which one refused.

### Deploy notes

- Check the logs after ~24h of uptime for Blizzard's 401 → token refresh, and for Riot 429 retries.

## [7.0.0] - 22-10-2026

### Changed

- **Breaking — WOW run details come from Blizzard**: each best run's `details` is now
  `{ "members": [{ name, realm, class, spec: { id, name, role }, race, itemLevel }] }`, built from Blizzard's
  `mythic-keystone-profile/season/{id}`. `realm` is the slug, `spec.name` is Blizzard's (e.g. "Holy", "Brewmaster", the
  same style as RaiderIO and `run.spec`, so `class` + `spec.name` identifies the icon), `class` and `spec.role` come
  from our spec table by Blizzard's spec id, and `itemLevel` is the item level the member had in that run. The RaiderIO
  roster (`roster`, member `region`,
  `ranks.score`) and `loggedDetails` (deaths) are gone.
- Each best run has a new `dungeonId` (RaiderIO's `map_challenge_mode_id`, the same id as Blizzard's dungeon). Runs are
  matched to Blizzard's best runs by `dungeonId` + `keyLevel` + timed (Blizzard keeps a best timed and a best untimed
  run
  per dungeon; a RaiderIO run is timed when `upgrades > 0`). A run with no match is stored with `details: null`.
- One Blizzard call per character fetches the members of all its best runs, instead of one RaiderIO `run-details` call
  per run. The call is skipped when every best run already has details from the previous sync (details are kept by
  `runId`, so a new best run triggers it). RaiderIO's `run-details` client is gone.
- `Spec` has a `role` (`tank` / `healer` / `dps`).
- The WOW sync logs no longer print run details reused/fetched/failed (per entity or in the summary) nor a match cache
  hit rate; the summary keeps entities cached/failed and the duration.
- The WOW guild resolver logs which guild it starts resolving (name, region/realm).
- **Scheduled WOW and WOW_HC data caching runs every 2h instead of every 30 min** (`CACHE_WOW_DATA_TASK`,
  `CACHE_WOW_HC_DATA_TASK`). Data rarely changes much in 30 min, and a view can still be synced on demand. LOL stays at
  30 min.
- **WOW sync no longer waits for slow entities in order**: entities are processed with `parMapUnordered` instead of
  `parMap`, so one entity stuck in RaiderIO retries (~22s) no longer holds back the ones after it. WOW_HC sync does the
  same.
- **Event subscriptions run on `Dispatchers.IO`**: in Ktor's development mode they inherited its
  `ClassLoaderAwareContinuationInterceptor`, which made `parMapUnordered` fail with "Flow invariant is violated" when
  syncing a new view. They now run like the scheduled tasks, without it.

### Deploy notes

- WOW `data_cache` must be wiped: old entries carry RaiderIO run details that the new model can't read.

## [6.0.3] - 20-10-2026

### Changed

- **Guild members are filtered by Blizzard's mythic rating**: resolving a WOW guild (view creation and
  `UPDATE_WOW_GUILDS`)
  checks each member's rating with Blizzard's `mythic-keystone-profile/season/{id}` instead of RaiderIO's profile, which
  timed out often and made big guilds take minutes. The season id is the current season in `wow_seasons`. A character
  Blizzard doesn't find, or with no rating that season, counts as 0. The 1000 cutoff doesn't change.
- `RaiderIoClient.getScore` is gone.
- **Run details are no longer retried**: `getRunDetails` makes a single attempt. RaiderIO fails
  often lately and the retries blocked the whole WOW sync. A run whose details fail is stored without them and fetched
  again on the next sync.
- **HTTP requests to third parties time out after 5s** instead of 15s (`HttpTimeout` on the shared client). With
  retries,
  a call that keeps timing out now gives up after ~24s instead of ~64s.
- **Sync logs say what actually happened**: WOW logs one line per entity with run details reused/fetched/failed. WOW,
  WOW_HC and LOL end with a summary of entities cached/failed (WOW_HC also skipped dead characters) and the duration in
  seconds instead of minutes. WOW adds run detail totals, and WOW and LOL the match cache hit rate (it printed a
  fraction as a percentage). RaiderIO's `access_key` is masked in timeout messages. The non-retryable
  "Retry aborted" and Blizzard's "token in good state" logs moved to TRACE.
- **Guild resolution logs one summary line** (kept / below minimum mythic+ score / failed) instead of a WARN per member.
  Members below the score are logged at TRACE; members whose rating couldn't be fetched still log a WARN.

### Deploy notes

- `wow_seasons` needs a current season (run `updateMythicPlusSeason` if it doesn't). Without one, creating a WOW guild
  view fails with "There is no current mythic+ season" and `UPDATE_WOW_GUILDS` skips new members.

## [6.0.2] - 20-10-2026

### Added

- **`extraArguments` in `GET /api/views/{id}`**: the view detail now returns the same `extraArguments` as
  `records[]` of `GET /api/views`, so the frontend can tell guild views apart (`extraArguments.isGuild`).
  Omitted when the view has none. Additive, no frontend change required.

## [6.0.1] - 19-10-2026

### Changed (breaking — requires frontend update)

- **No backend class names in the API**: every polymorphic `type` is now a short game id.

  | Type                 | Before                                                          | Now                | Where                                                                                     |
  |----------------------|-----------------------------------------------------------------|--------------------|-------------------------------------------------------------------------------------------|
  | `EntityRequest`      | `com.kos.entities.domain.WowEntityRequest` / `LolEntityRequest` | `wow` / `lol`      | requests of `POST /api/views`, `PUT`/`PATCH /api/views/{id}`, `POST /api/entities/exists` |
  | `ViewExtraArguments` | `com.kos.views.WowExtraArguments` / `WowHardcoreExtraArguments` | `wow` (both games) | view requests, and `records[]` of `GET /api/views`                                        |
  | `Entity`             | `com.kos.entities.domain.WowEntity` / `LolEntity`               | `wow` / `lol`      | `entities[]` of `GET /api/views/{id}`                                                     |

  `wow` entity requests and entities are shared by `WOW` and `WOW_HC` views; the view's `game` tells them apart.
- **One WoW extra arguments shape for `WOW` and `WOW_HC`**: `{"type": "wow", "isGuild": true | false}`.
  `WowHardcoreExtraArguments` (`wow_hc`), `season` (never read) and `guild` (`RESOLVE`/`EXISTENCE`) are gone:
  `RESOLVE` is now `isGuild: true`, and `EXISTENCE` was an internal mode of `POST /api/entities/exists/guild`, now
  `WowGuildResolver.exists` instead of fake extra arguments. The API rejects unknown fields, so sending `season` or
  `guild` returns 400.

### Changed

- **Guild resolution split from entity resolution**: new `WowGuildResolver` and `WowHardcoreGuildResolver` are
  `EntityResolver`s that own roster reading, member filtering and the guild payload.
  `EntityResolverProvider.resolverFor(game, extra)`
  picks the guild resolver when `isGuild` is true, so `WowEntityResolver` / `WowHardcoreEntityResolver` only resolve
  characters and `EntityResolver.resolve` no longer takes extra arguments. `EntityResolver.game` removed (unused).
  `WowHardcoreGuildResolver` delegates member validation to `WowHardcoreEntityResolver`.
- `getCurrentAndNewEntities` moved from the `EntityResolver` interface to an `EntitiesRepository` extension;
  `WowGuildUpdater` no longer depends on `WowEntityResolver`.
- `POST /api/entities/exists/guild` answers from `wow_guilds` when the guild is already tracked, and only asks Blizzard
  otherwise. Same response shape.

### Fixed

- `POST /api/views`, `PUT` and `PATCH /api/views/{id}` reject entities of another game (e.g. a `wow` entity in a `LOL`
  view) with a 400 instead of storing the event and failing later when it is processed. `POST /api/entities/exists`
  does the same instead of failing while resolving.

### Deploy notes

- Wipe `events` and `views` (`TRUNCATE events, views CASCADE`, which also empties the tables referencing views:
  `view_entities`, `wow_guilds`): both store the old `type` and are not migrated. Existing user views are lost.
- Do **not** reset the `event_versions` sequence nor the `subscriptions` rows — new events must keep versions above
  what each subscription already processed.
- Deploy when no view operation is in flight: events not yet processed by every subscription are lost with the wipe.

## [6.0.0] - 18-10-2026

### Changed (breaking — requires frontend update)

- **Own API contract for cached entity data**: the JSON no longer mirrors RaiderIO/Riot naming.
    - `Data` discriminator (`type`): `com.kos.clients.domain.RaiderIoData` → `wow`,
      `com.kos.clients.domain.RiotData` → `lol`, `com.kos.clients.domain.HardcoreData` → `wow_hc`.
    - Mythic+ runs: `keystone_run_id` → `runId`, `short_name` → `shortName`, `mythic_level` → `keyLevel`,
      `num_keystone_upgrades` → `upgrades`, `completed_at` → `dateCompleted`, `clear_time_ms` → `clearTimeMs`,
      `par_time_ms` → `dungeonTimeMs`.
    - Run details: `logged_details` → `loggedDetails`, `approximate_died_at` → `approximateDiedAt`, region
      `short_name` → `shortName`.
    - LoL `leagues` keys: `RANKED_SOLO_5x5` → `SOLO_Q`, `RANKED_FLEX_SR` → `FLEX_Q`.
    - `GET /api/sources/wow/static`: `is_main_season` → `isCurrentSeason`, `blizzard_season_id` → `blizzardSeasonId`,
      dungeon `short_name` → `shortName`, `challenge_mode_id` → `dungeonId`, `icon_url` → `icon`.

### Changed

- **Third-party anti-corruption layer**: `RaiderIoClient`, `BlizzardClient` and `RiotClient` now return our own
  types; provider DTOs (`*Response` in `clients/domain`) are translated inside each client by
  `clients/<provider>/<Provider>Mappers.kt`. A provider field change only touches its DTO and mapper.
    - `datacache.domain` holds only what is persisted and served by the API (`WowData`, `LolData`,
      `WowHardcoreData` — renamed from `RaiderIoData`/`RiotData`/`HardcoreData`).
    - Sync working models live next to their synchronizer in `sources/<game>/*SyncDomain.kt`; models used by
      resolvers (`GuildRoster`, `WowCharacter`, `WowRealm`, `LolSummoner`, `RiotAccount`) live in `entities.domain`.
    - Hardcore realm detection moved to the Blizzard mapper (`WowRealm.isHardcore`).
    - Riot league entries with an unknown queue type are now skipped instead of failing the whole sync.

### Added

- **`ThirdPartyDecouplingTest`** (ArchUnit): nothing outside `com.kos.clients` may depend on
  `com.kos.clients.domain`. Known exception: WOW_HC static items (`wow_classic_static_items` stores Blizzard-format
  JSON) and its converter scripts.

### Deploy notes

- Wipe the impacted tables (`data_cache`, `wow_seasons`, …): stored JSON uses the old format and is not migrated.
- Run the `updateMythicPlusSeason` task manually afterwards (it is not scheduled); until then
  `GET /api/sources/wow/static` returns 404.

## [5.12.0] - 06-09-2026

### Added

- **`EVENT_CLEANUP_TASK`**: new scheduled task, run every 3 days, that purges old rows from the `events` table to keep
  it bounded on a resource-constrained Postgres plan.
    - New `events.timestamp` column (migration `V1788644922`), plus an index — `version` alone (a monotonic sequence)
      carried no wall-clock information to filter by age.
    - `EventStore.deleteEventsOlderThan(timestamp, upToVersion)` deletes only rows that are both older than the cutoff
      and at or below `upToVersion`, implemented in `EventStoreDatabase` and `EventStoreInMemory`.
    - `EventCleanupTaskRunner` computes `upToVersion` as the minimum `version` already processed across all registered
      `EventSubscription`s (`views`/`sync-lol`/`sync-wow`/`sync-wow-hc`/`entities`), so an event is never deleted
      before every subscription has consumed it — guards against silent event loss if a subscription falls behind or
      a future one needs to replay from the beginning.

## [5.11.0] - 29-08-2026

### Added

- **WoW retail guild views**:
    - `WowEntityResolver` now supports `isGuild` for WOW (previously only WOW_HC), resolving the current roster from
      Blizzard's retail guild endpoint (new `BlizzardClient.getRetailGuildRoster()`) and filtering to max-level (90)
      characters.
    - Guild members are only tracked if they hold a RaiderIO mythic+ score — new `RaiderIoClient.getScore()` — rather
      than merely existing. Characters with no score are reported as `unchecked` (`NotCompetitiveCharacter`) instead
      of being silently dropped or included.
- **`UPDATE_WOW_GUILDS` task**:
    - New `UpdateWowGuildsTaskRunner` + `WowGuildUpdater`, scheduled daily like the existing
      `UPDATE_WOW_HARDCORE_GUILDS`. Refreshes each tracked WOW guild view's roster: inserts newly-qualifying members
      and disassociates entities that have left the guild since the last sync.

### Changed

- **`wow_guild` / `wow_hardcore_guild` tables merged**: both guild types are now stored in a single `wow_guild` table,
  distinguished by `game` (`WOW` vs `WOW_HC`). `WowGuildsRepository` (`insertGuild`/`getGuilds`) now takes/filters by
  `game` accordingly.

### Fixed

- **RaiderIO "character not found" no longer misclassified in `getScore()`**: the same disambiguation `exists()`
  already had (a 400 with "Could not find requested character" in the body isn't a real failure) is now applied to
  `getScore()` too — resolves to a score of `0.0` instead of noisy retry-abort logging and an incorrect `unchecked`
  result.
- **WOW_HC roster resolution could crash on mixed-case character names**: `WowHardcoreEntityResolver` built lookup
  requests directly from Blizzard's roster response, which preserves the original name casing, surfacing as a
  `NullPointerException` inside `resolve()`. Character names from the roster are now normalized to lowercase before
  use, matching how WOW character names are stored everywhere else.

## [5.10.0] - 20-08-2026

### Added

- **`POST /entities/exists`**:
    - Checks whether a batch of characters exist for a game (WOW/LOL/WOW_HC) before adding them to a view, reusing each
      game's existing `EntityResolver`. Response is `{exist, nonExisting, unchecked}` — `unchecked` (WOW only so far)
      separates "confirmed doesn't exist" from "couldn't confirm due to a third-party error", so a transient RaiderIO
      hiccup no longer gets reported as a nonexistent character.
    - Gated by a new `check entities exist` activity.
    - `CreateEntityRequest` renamed to `EntityRequest` project-wide (it now also backs search and existence-checking,
      not just creation) — pure rename, no wire-format change.

### Fixed

- **Third-party request timeouts surfaced as unhandled exceptions**: `fetchFromApi` now catches
  `HttpRequestTimeoutException` and maps it to a modeled `TimeoutError` instead of letting it escape as a raw exception.
- **RaiderIO "character not found" was indistinguishable from a malformed request**: both return HTTP 400.
  `RaiderIoClient.exists()` now returns `Either<ClientError, Boolean>` (previously a bare `Boolean` that silently
  treated any failure as "doesn't exist") and disambiguates "not found" by checking the response body's message text.

### Improved

- **Resolver concurrency**: `WowEntityResolver`/`WowHardcoreEntityResolver`/`LolEntityResolver.resolve()` and
  `EntityResolver.getCurrentAndNewEntities` now use bounded `arrow.fx.coroutines.parMap` instead of unbounded
  `map { async {} }.awaitAll()`, closing the same class of unbounded-concurrency risk previously fixed in the sync
  layer — WOW_HC could otherwise cancel an entire batch via one timed-out Blizzard call.

### Removed

- Unused exponential-backoff retry helper (`Retry.retryEitherWithExponentialBackoff`) — dead code, no caller.

## [5.9.0] - 12-08-2026

### Fixed

- **Event subscriptions could wedge forever on a bad event**:
    - A processing exception used to leave the subscription's cursor rewound to the same event, retrying it indefinitely
      and blocking every event behind it. The exponential-backoff retry wrapper around `process()` was removed — it was
      dead code (no processor ever returned a modeled failure, and thrown exceptions bypassed it anyway) and retrying
      was the wrong instinct regardless: a failure here means something is broken in the event's own data, not a
      transient external condition.
    - Every failure (thrown or modeled) now produces a terminal, redeliverable `OperationFailedEvent`, and the
      subscription's cursor advances past it instead of stalling.
- **Operation status could be permanently poisoned by a stale failure**:
    - `OperationsService.getOperationStatus` used to let any past `OperationFailedEvent` mark an operation `FAILED`
      forever, even if a later redelivery completed it successfully. Completion now always wins over a stale failure.
- **Graceful shutdown could be misrecorded as a processing failure**:
    - `CancellationException`, thrown when a subscription's coroutine is cancelled on shutdown, is a `RuntimeException`
      subtype and was being caught by the same handler as real failures. It's now excluded via Arrow's `NonFatal`,
      matching how `Either.catch` already treats it.

### Improved

- **Failure recording centralized into `EventSubscription`**:
    - Processors (`ViewsEventProcessor`, `EntitiesEventProcessor`, `GameSyncEventProcessor`) no longer hand-construct
      failure events — they just propagate `Either<ServiceError, EventProcessOutcome>`, and
      `EventSubscription.processPendingEvents` is now the single place that records failures and logs outcomes.
    - Added `EventProcessOutcome` (`Processed`/`Skipped`) so a processor that ignores an event it doesn't own is
      distinguished from one that actually did work — fixing misleading `INFO ... processed successfully` logs that
      previously fired from every subscription (`sync-wow`, `sync-wow-hc`, `sync-lol`, etc.) even for events irrelevant
      to them.

## [5.8.0] - 07-08-2026

### Improved

- **WoW and WoW HC sync now process entities concurrently**:
    - Replaced the sequential `buffer(10).collect{}` entity loop (which never actually ran entities in parallel despite
      the naming) with `arrow.fx.coroutines.parMap`, bounded by `WOW_SYNC_CONCURRENCY` / `WOW_HC_SYNC_CONCURRENCY`
      (default 10 each).
    - A rate-limiter timeout (`RequestNotPermitted`) on one entity no longer aborts the whole sync batch — it's now
      isolated as a per-entity error like any other sync failure.
- **Database connection pool size increased**:
    - `HikariConfig.maximumPoolSize` default raised from 3 to 10, configurable via `POSTGRES_MAX_POOL_SIZE`. The old
      hardcoded value was shared across all HTTP traffic and background sync work, causing endpoints to stall during
      sync.

### Fixed

- **Concurrent WoW sync crash on shared cached data**:
    - Entities sharing a cached RaiderIO mythic+ run could crash the sync with
      `IllegalStateException: Flow invariant is violated` once entities were processed concurrently. Fixed by using
      `parMap`'s ordered variant instead of `parMapUnordered`, which avoids emitting from within the racing coroutine.

## [5.7.0] - 29-07-2026

### Added

- **Per-game sync budget cap**:
    - `getEntitiesOlderThan(game, olderThanMinutes, maxEntities)` now caps how many entities are selected per sync
      cycle, per game, prioritizing never-synced entities over stale ones.
    - Configurable via `LOL_SYNC_BUDGET` / `WOW_SYNC_BUDGET` / `WOW_HC_SYNC_BUDGET` env vars (defaults 65 / 3300 /
      4860).
    - New `data_cache_game_entity_id_inserted_idx` index supports the ordering/truncation at the query level.
- WoW HC sync is now also filtered by the 30-minute staleness threshold, matching WoW/LoL (previously synced
  unconditionally every cycle).

### Refactor

- `CacheLolDataTaskRunner` / `CacheWowDataTaskRunner` / `CacheWowHcDataTaskRunner` merged into a single
  `CacheGameDataTaskRunner(game, type, ...)`.

## [5.6.0] - 12-07-2026

### Improved

- **`RaiderIoHTTPClient` rate limiting and API key support**:
    - All requests now include an `access_key` query parameter sourced from the `RAIDERIO_API_KEY` environment variable.
    - A Resilience4j `RateLimiter` (1000 requests/min, 5s timeout) is applied transparently via a single internal
      `apiGet()` wrapper, covering all client methods without changes at the call site.
- **WoW and WoW HC sync refactored to channel-based concurrent pattern**:
    - Both synchronizers now use a producer/consumer architecture with `asFlow().buffer(10)` for concurrent entity
      fetching and a `Channel<DataCache>` with `buffer(50)` for decoupled DB writes.
    - Per-entity errors are isolated — a failed sync for one entity no longer aborts the rest.
    - Season and cutoff data are fetched once upfront for all entities rather than once per entity.
- **30-minute cache filter applied to WoW entity selection**:
    - `getEntitiesOlderThan` for WoW now skips entities synced within the last 30 minutes, matching the existing LoL
      behaviour. Entities with no cache entry are always included.

## [5.5.0] - 18-05-2026

### Added

- **`POST /api/tasks` now returns the task ID in the response body**:
    - The response body is `{"id": "<taskId>"}` so consumers can poll `GET /api/tasks/{id}` without parsing the
      `Location` header.
- **`CACHE_GAME_VIEW_DATA_TASK` cooldown support**:
    - Returns `ERROR` with a `retryAfter` timestamp if the view was synced within the cooldown window (default 300s,
      configurable via `VIEW_SYNC_COOLDOWN_SECONDS`).
    - Returns `SUCCESSFUL` with a `retryAfter` timestamp indicating when the next sync is allowed, so the frontend can
      disable the sync button accordingly.
- **`SERVICE` role can now run and query tasks**:
    - Granted the `run task`, `get task`, and `get tasks` activities to the `service` role via DB migration.

### Refactor

- **`CacheGameViewDataTaskRunner` validation uses Arrow `either`**:
    - Early-exit validation (missing `viewId`, view not found, cooldown active) is now expressed as an `either` block
      with `raise`/`ensure`, replacing nested `if`/`return` imperative checks.

## [5.4.0] - 17-05-2026

### Added

- **`CACHE_GAME_VIEW_DATA_TASK`**:
    - New task that syncs entity data for a specific view, identified by a `viewId` argument.
    - The game is inferred from the view itself — no game argument needed.
    - Returns `ERROR` if `viewId` is missing or the view does not exist.

### Refactor

- **`TaskRunner` abstraction**:
    - Extracted all task logic out of `TasksService` into dedicated `TaskRunner` implementations, one per task type.
    - `TasksService` is now a thin dispatcher (~20 lines) delegating to a `TaskRunnerProvider`.
    - Abstract `CacheGameDataTaskRunner(game: Game)` base class shared by `CacheLolDataTaskRunner`,
      `CacheWowDataTaskRunner`, and `CacheWowHcDataTaskRunner`.
- **`ScheduledTaskRunnable` consolidates four identical runnables**:
    - `TokenCleanupRunnable`, `TasksCleanupRunnable`, `UpdateLolEntitiesRunnable`, and `UpdateWowGuildsRunnable`
      replaced by a single generic `ScheduledTaskRunnable`.

### Fixed

- **`CACHE_CLEAR_TASK` with no game argument now clears all caches**:
    - Previously returned `ERROR` when no game was provided. A null game is now correctly forwarded to
      `clearCache(null)`, which clears data for all games.

## [5.3.0] - 12-05-2026

### Added

- **Operation Status Endpoint** (`GET /api/operations/{id}`):
    - Introduced a new endpoint to check the status of an async operation by its ID.
    - Requires JWT authentication and the `get operation status` activity.
    - Returns a JSON object with the following shape:
        ```json
        {
          "id": "<operationId>",
          "status": "PENDING | COMPLETED | FAILED",
          "resourceId": "<viewId, if completed>",
          "reason": "<failure reason, if failed>"
        }
        ```
    - `PENDING` — the operation has been queued but not yet resolved.
    - `COMPLETED` — the operation finished successfully; `resourceId` contains the ID of the created or synced view.
    - `FAILED` — the operation could not be completed; `reason` describes why.
    - Returns `404` if no events are found for the given operation ID.

### Refactor

- **`GameSyncEventProcessor` consolidates game-specific processors**:
    - `LolEventProcessor`, `WowEventProcessor`, and `WowHardcoreEventProcessor` have been merged into a single
      `GameSyncEventProcessor`, removing ~380 lines of duplicated synchronization logic.

## [5.2.0] - 17-04-2026

### Improved

- **`WowEntitySynchronizer` avoids redundant `getRunDetails` calls across syncs**:
    - `RunDetails` (roster composition, death logs) for a Mythic+ run don't change between syncs. Previously, every
      synchronization called `raiderIoClient.getRunDetails` for every best run of every character unconditionally.
    - The synchronizer now loads the most recent cached `RaiderIoData` for each entity before enriching runs. Runs
      already present in the persistent cache skip the third-party call entirely and reuse the stored details.
    - Runs not found in the persistent cache are still fetched via the existing `DynamicCache`, which deduplicates
      requests within a single sync for runs shared across multiple entities.

## [5.1.0] - 02-04-2026

### Added

- **Run details embedded in `WowEntitySynchronizer`**:
    - The synchronizer now fetches Mythic+ run details from Raider.IO for each best run during entity synchronization,
      so the frontend no longer needs a dedicated API call.
    - Run details (roster with character name, class, spec, realm, region, role, score, and death count) are stored in
      `RaiderIoData.mythicPlusBestRuns` as `EnrichedMythicPlusRun(run=..., details=...)` rather than embedded inside
      `MythicPlusRun`.
    - A `DynamicCache` is used to deduplicate requests — since multiple characters can share the same keystone run ID,
      each unique run is fetched only once per sync cycle. Hit rate is logged at debug level.
    - If a run detail fetch fails, the sync continues with `details` set to `null` for the affected
      `EnrichedMythicPlusRun` (logged as a warning; not propagated as a task error). If the current season is
      unavailable, run detail fetching is skipped entirely and all runs are stored with `details = null`, but profile
      caching proceeds normally.
- **Extended `MythicPlusRun` fields**:
    - Added `keystone_run_id` (`runId`), `completed_at` (`completionTime`), and `clear_time_ms` (`clearTimeMs`) to the
      Raider.IO run domain model.
- **Season slug support**:
    - Added `slug` field to the `Season` and `WowSeason` domain models.
    - Season slug is now persisted to the database during the Mythic+ season sync task.
    - Added DB migration to add the `slug` column to the `mythic_plus_seasons` table.

### Fixed

- **Nullable `logged_details` in run details response**:
    - `logged_details` returned by Raider.IO can be `null` for unlogged runs. The field is now correctly treated as
      nullable, preventing a JSON parse error for those runs. Death count defaults to `0` when `logged_details` is
      absent.

## [5.0.0] - 20-01-2026

### Refactor

- **Improved Error Handling Across Layers**:
    - Refactored error handling between **client**, **service**, and **controller** layers to ensure consistent error
      propagation and mapping.

## [4.5.1] - 05-12-2025

### Added

- **Mythic+ Season Sync Task**:
    - Implemented a new task that can be **manually triggered via controller** to retrieve the **current Mythic+
      season** of the active World of Warcraft expansion.
    - When executed, the task updates the database with season-related information, including:
        - The **current dungeon pool**
        - Any additional season metadata exposed by the Blizzard API
    - Ensures that tracked Mythic+ data remains aligned with the official live season.

## [4.5.0] - 18-11-2025

### Added

- **Mythic+ Season Sync Task**:
    - Implemented a new task that can be **manually triggered via controller** to retrieve the **current Mythic+
      season** of the active World of Warcraft expansion.
    - When executed, the task updates the database with season-related information, including:
        - The **current dungeon pool**
        - Any additional season metadata exposed by the Blizzard API
    - Ensures that tracked Mythic+ data remains aligned with the official live season.

### Added

- **Extra Arguments Support for WoW & WoW Hardcore Views**:
    - Added the ability to include **extraArguments** when creating new views for **World of Warcraft** and **World of
      Warcraft Hardcore**.
    - This enables specifying additional configuration such as:
      ```json
      "extraArguments": {
          "type": "com.kos.views.WowExtraArguments",
          "season": 15,
          "isGuild": false
      }
      ```
    - The system now correctly validates these arguments according to the selected game type.

## [4.4.0] - 22-02-2025

### Added

- **Search Individual Entities Endpoint** (`GET /api/entities`):
    - Introduced a new endpoint to search for **individual entities** rather than only tracking groups through views.
    - Supports searching for **World of Warcraft (WOW), WoW Hardcore (WOW_HC), and League of Legends (LOL)** entities.
    - **Required query parameters depend on the game type**:
        - **WoW & WoW Hardcore** → `name`, `region`, `realm`
        - **LoL** → `name`, `tag`
        - `game` parameter is always required (Possible values are `wow`, `wow_hc` and `lol`)
    - If required parameters are missing or an unknown game is provided, the API returns `400 Bad Request`.

## [4.3.3] 25-01-2025

### Added

- **Feature Alias**: Added a feature to define aliases for entities associated with views.
    - This allows users to create and manage custom names for entities, enhancing clarity and usability when working
      with complex data structures or multiple entities in a view.

## [4.3.2] 16-01-2025

### Added

- **League of Legends API Update**: The League of Legends API now retrieves the match-up for every game, allowing users
  to view the match-up information for each character in every game.

## [4.3.1] 10-01-2025

### Added

- **WoW Classic Characters Differentiation**: Characters of WoW Classic with the same name, server, and region are now
  uniquely identified using the internal Blizzard identifier.
    - This ensures accurate handling and distinction of characters sharing similar attributes.

### Fixed

- **WoW Hardcore Characters Death Flagging**:
    - **Non-Existent Characters**: Hardcore characters that do not exist are now flagged as dead.
    - **API Removal Handling**: Characters returning a `404` from the Blizzard API are flagged as dead, reflecting their
      removal from the Blizzard database.
    - **Repository Cleanup**: Characters returning a `404` are removed from the characters repository if no record
      exists for them in the cache.
        - This prevents stale or invalid entries from persisting in the database.

## [4.3.0] 22-12-2024

### Added

- **Metadata in Get Views Endpoint**: Introduced support for including metadata in the `Get Views` endpoint. By using
  the `include` parameter with the value `metadata`, users can now receive additional information, such as the total
  number of views. This is especially useful for users implementing pagination.

### Fixed

- **Featured Views Query Parameter**: Resolved an issue where the `featured` query parameter in the `Get Views` endpoint
  was not functioning as intended.

## [4.2.3] 17-12-2024

- **Limit and pagination added for Get Views Endpoint**:

## [4.2.2] 15-12-2024

### Added

- **Queue Status Endpoint**: Introduced a new endpoint to check the status of queues.
    - This feature provides visibility into the progress and state of queued events.

## [4.2.1] 12-12-2024

### Added

- **Featured Filter for Get Views Endpoint**: Added a new filter to the Get Views endpoint, enabling the retrieval of
  featured views from all games or a specific game. This enhancement allows users to quickly access highlighted views.

## [4.2.0] 15-11-2024

### Added

- **WoW Hardcore Views**: Introduced support for **World of Warcraft Hardcore Views**, allowing users to create and
  manage views specifically for hardcore characters.
- **Event Sourcing for WoW Characters**: Synchronization for WoW characters, including **Mythic+** and **Hardcore**, is
  now handled via event sourcing, improving efficiency and scalability.

## [4.1.1] 15-11-2024

### Added

- **Game-Based View Filtering**: Introduced a new filter to retrieve views specific to a particular game.
    - This enhancement improves user experience by allowing targeted retrieval of views for games like "World of
      Warcraft" or "League of Legends."

## [4.1.0] 12-11-2024

### Changed

- **Credentials System Update**: Enhanced the credentials management system with new requirements and modifications:
    - **Create Credential**: Now requires a set of roles to be provided in the request, ensuring that each credential is
      created with defined permissions.
    - **Edit Credential**: Endpoint updated to `/credentials/{user}` (previously `/credentials`). This operation now
      requires both `password` and `roles` to be included in the request.
    - **Patch Credential**: Introduced a new `PATCH` endpoint for credentials, similar to the edit functionality but
      with flexibility—fields such as `password` and `roles` can be optionally included.

### Removed

- **Activity and Role Management**: Removed the ability to create or delete activities and roles directly, streamlining
  the credential's system.

## [4.0.1] 10-11-2024

### Changed

- **League of Legends Background Sync**: Now league of legend background sync is optimized and only syncs characters
  that have not been synced by any other source.

## [4.0.0] 09-11-2024

### Added

- **Event Sourcing Implementation**: Introduced a major architecture change with event sourcing for resource management.
  Previously, creating large views was not sustainable, as it required waiting for external systems to respond before
  proceeding. Now, when a user creates a view, an operation is queued, and an operation ID is returned, which will be
  used to track the status of the requested action over the resource.
- **View Creation Process**: Views will be created once the subscriptions process the queued events, improving the
  overall efficiency of resource handling and allowing for better scalability.
- **Queue System for Syncing League of Legends Characters**: League of Legends view updates now send characters for
  updates via queues, in addition to the background task. This ensures that views can be populated faster, as characters
  receive individual updates immediately, instead of waiting for a scheduled or forced background task to run.

### Changed

- **JWT-Based Authentication System**: Replaced the existing token system with JSON Web Tokens (JWT) to enhance
  authentication efficiency and reduce database load.
    - **Self-Contained Permissions**: Permissions are now embedded directly within the JWT, removing the need to query
      the database for permission checks on each request.
    - **Improved Performance**: This change significantly improves response times for authenticated requests by reducing
      dependency on database lookups for role-based access validation.
    - **Security Enhancements**: JWTs are securely signed, ensuring token authenticity and integrity without frequent
      database validation.

## [3.5.1] 04-11-2024

### Added

- **Character Limit by Role in Views**: Introduced a new feature that limits the maximum number of characters allowed
  per view based on user roles.

## [3.5.0] 03-11-2024

### Added

- Introduced a daily update for League characters to refresh summoner details, including summoner icon, summoner level,
  Riot name, and Riot tag every 24 hours.
- Optimized further the League Character's Sync by allowing the reuse of match data across multiple players in the same
  synchronization batch, leveraging dynamic programming to minimize calls. While this may not drastically increase
  capacity, it significantly improves efficiency in the synchronization process.

### Changed

- Updated the `getData` and `getCachedData` endpoints to include the `viewName` in the response. This change may break
  integration with existing frontends expecting the previous response format.

## [3.4.1] 01-11-2024

### Improved

- Implemented a mechanism to reuse cached matches, significantly reducing unnecessary API calls and improving League
  caching time.

## [3.4.0] 31-10-2024

### Improved

- Enhanced caching service for League characters, allowing for larger views with a greater number of matches per
  character.
- Integrated `Flow` and `Channels` to optimize memory usage, ensuring more efficient handling of concurrent data
  streams.

## [3.3.0] 30-10-2024

### Added

- **Task Filtering by Type**: Introduced a new feature allowing tasks to be filtered by `taskType`.
    - This enhancement improves user control and efficiency by enabling targeted task retrieval.

- **Query Parameter Validation**: Added validation for query parameters to ensure data integrity and prevent potential
  errors.

## [3.2.0] 28-10-2024

### Changed

- **View Limit by Role**: Updated the view creation limit to be role-based instead of a fixed number:
    - **Admin** now have no limit on the number of views they can create.
    - **User** remain limited to a maximum of **2** views.

  This enhancement provides greater flexibility and control, especially for administrators managing multiple views.

## [3.1.0] 18-10-2024

### Added

- **Behavior Change**: The run task endpoint now returns the task ID in the `Location` header upon successful execution.

### Changed

- **Endpoint Update**: Changed endpoint from `POST /api/tasks/run` to `POST /api/tasks`.

## [3.0.1] 17-10-2024

### Fixed

- **League Match Retrieval Bug**: Resolved a bug that prevented League matches for cached characters from being
  retrieved correctly across different queue types.
    - This fix ensures accurate and reliable match data for all queue types, improving the integrity of character
      performance information.

## [3.0.0] 13-10-2024

### Added

- **Background Task Management API**: Implemented a comprehensive API for managing background tasks:
    - **Immediate Execution**: Added an endpoint to execute background tasks immediately.
    - **Task Retrieval**: Introduced endpoints to retrieve all tasks and to fetch a specific task by its ID.
        - This enhancement improves task management capabilities and provides users with better control and visibility
          over background processes.

### Changed

- **Task Execution Timing**: Modified the execution logic for background tasks so that they are not executed every time
  the server starts. Instead, the first execution is delayed, taking into account the last time each task was executed.

## [2.0.0] 05-10-2024

### Added

- **Multi-Game View Creation**: Expanded functionality to allow the creation of both World of Warcraft views and League
  of Legends views.
    - Users can now create, manage, and customize views for both games within the same application, enhancing
      versatility and user engagement.

- **New Field: Game**: Introduced a new field, "game," within the scope of views, which can be "WOW" or "LOL." This
  field is required in both create and edit requests for views.
- **Character Request Types**: Specified that the types `com.kos.characters.WowCharacterRequest`
  and `com.kos.characters.LolCharacterRequest` need to be sent as part of the view requests when adding characters due
  to a software limitation.

## [1.3.0] 30-09-2024

### Added

- **Background Task Execution Results Registration**: Enhanced the existing background task execution logging by now
  registering the results of each execution in the database.
    - This addition allows for detailed tracking of task outcomes, improving the monitoring and analysis capabilities of
      background processes.

## [1.2.0] 23-09-2024

### Added

- **PATCH Method for Views**: Implemented a PATCH feature over views with its endpoint.
    - Users can now modify view fields one by one, offering greater flexibility compared to the previous PUT method,
      which required submitting all fields.

## [1.1.0] 09-06-2024

### Added

- **View Publishing Feature**: Introduced the ability to publish views.
    - Views can now be marked as published, making them visible to everyone, or kept unpublished, allowing only the
      owner to view and edit them.

## [1.0.0] 25-04-2024

### Added

- **Role-Based Access Control**: Implemented endpoint protection by activities, where users are assigned roles
  containing the activities they can perform.
    - This change enhances application security and user management, allowing for fine-grained access control.

## [0.3.0] 24-01-2024

### Fixed

- **Character Duplication Bug**: Resolved a bug that allowed the creation of characters with the same name due to
  capitalization differences.
    - Now, character names are normalized to ensure uniqueness regardless of letter casing, preventing duplication.

## [0.2.0] 29-11-2023

### Added

- **Character Existence Check**: Implemented a validation step to check for the existence of characters in the external
  API before allowing their creation in the system.
    - This ensures that only valid and existing characters are created, improving data integrity and reducing potential
      errors.

## [0.1.9] 22-11-2023

### Changed

- **Cache Data Task Optimization**: Updated the character caching background task to retrieve data from the external API
  concurrently instead of sequentially.
    - This enhancement significantly improves the speed and efficiency of the caching process, reducing overall latency
      and resource consumption.

## [0.1.8] 17-11-2023

### Added

- **Background Tasks**: Implemented two new background tasks to improve application performance and maintenance:
    - **Character Caching Task**: A scheduled task to cache character data, enhancing retrieval speed and reducing load
      on the database.
    - **Expired Token Cleanup Task**: A scheduled task to regularly clean up expired tokens, ensuring efficient use of
      storage and maintaining security.

## [0.1.7] 11-11-2023

### Added

- **Password Encryption**: Implemented encryption for user passwords before storing them in the repository.
    - Passwords are now hashed using a secure algorithm, enhancing security and protecting user data.

## [0.1.6] 11-11-2023

### Added

- **Refresh Token Feature**: Implemented a new refresh token mechanism to enhance user authentication.
    - The login response now delivers two tokens:
        - **Access Token**: Used for authenticating API requests.
        - **Refresh Token**: Allows users to obtain a new access token without re-entering credentials.

### Changed

- **Login Response**: Updated the login endpoint to return both the access token and the refresh token, improving
  session management and security.

## [0.1.5] 08-11-2023

### Added

- **Access Control System**: Implemented a new authentication system using access tokens and user credentials.

### Changed

- **Endpoint Authorization**: Updated existing API endpoints to require authentication via access tokens or credentials.

## [0.1.4] 07-11-2023

### Added

- **Edit Password Endpoint**: Introduced a new endpoint `PUT /api/credentials` for users to update their passwords.

## [0.1.3] 04-11-2023

### Added

- **Delete View Feature**: Implemented the ability to delete views.
    - Users can now remove views they no longer need, enhancing view management capabilities.

## [0.1.2] 04-11-2023

### Added

- **Expired Token Prevention**: Implemented logic to prevent the use of expired tokens.
    - API endpoints now validate token expiration before processing requests, ensuring enhanced security and user
      experience.
- **Persistent Tokens**: Introduced persistent tokens that never expire.
    - These tokens allow users to maintain long-term sessions without needing to re-authenticate frequently.

## [0.1.1] 04-11-2023

### Added

- **Name Field for Views**: Introduced an extra field, **name**, for views.
    - This field is now required when creating and editing views, enhancing the identification and management of views.

## [0.1.0] 02-11-2023

### Fixed

- **View Editing Issue**: Resolved a problem that prevented users from editing views correctly.
    - The fix ensures that all necessary data is correctly loaded and updated during the edit process, enhancing user
      experience and functionality.

## [0.0.4] 01-11-2023

### Added

- **Dockerfile**: Created a Dockerfile to simplify the deployment process.
    - This Dockerfile allows for easy containerization of the application, ensuring consistent environments across
      different deployment targets.

## [0.0.3] 14-09-2023

### Added

- **Database Configuration**: Introduced configuration settings for connecting to the database, including connection
  strings and credentials.

### Changed

- **Repository Upgrade**: Transitioned the repository from a volatile in-memory storage to a real database.
    - This change enhances data persistence, reliability, and scalability.

## [0.0.2] 26-07-2024

### Added

- **Maximum Views Limit**: Set the maximum number of views that a user can create to **2**.
    - This limit is enforced to optimize resource usage and ensure fair access for all users.

## [0.0.1] 26-07-2024

### Added

- **Code Coverage Enforcement**: Implemented code coverage checks for the project.
    - Pull requests will now fail if tests do not cover at least **75%** of the code, ensuring better testing practices
      and higher code quality.

### Changed

- **Continuous Integration Configuration**: Updated CI pipeline to include code coverage metrics as part of the testing
  process.

## [0.0.0] 25-07-2023

### Added

- Initial release with core features.