# API mock

An in-memory mock of the backend API for frontend development. It implements every endpoint under `/api` with
the same contract as the backend: request validation, permissions per role, `application/problem+json` errors,
asynchronous operations and tasks, and per-game data payloads. It doesn't call Blizzard, Raider.IO or Riot.

It listens on port 8080 like the backend, so don't run both at the same time.

## Running

```bash
npm install
npm start          # with nodemon, restarts on changes
npm run serve      # plain node
npm test           # contract tests
```

Point a frontend at it with `REACT_APP_API_HOST=http://localhost:8080`.

State lives in memory and is rebuilt from `resources/seed` on every start. `POST /mock/reset` (outside `/api`)
restores the seed without restarting.

### Configuration

| Variable | Default | What it does |
| --- | --- | --- |
| `PORT` | `8080` | Port to listen on. |
| `MOCK_OPERATION_DELAY_MS` | `3000` | Time an operation stays `PENDING`. Halfway through, the change is visible (e.g. the new view exists) and deletions and entity syncs are `COMPLETED`. At the end, view data is synced and the operation is `COMPLETED`. |
| `MOCK_TASK_DELAY_MS` | `2000` | Time a task stays `PENDING`. |
| `MOCK_ACCESS_TOKEN_MINUTES` | `15` | Access token lifetime, like the backend. Lower it to test the refresh flow. |
| `VIEW_SYNC_COOLDOWN_SECONDS` | `300` | Cooldown of `CACHE_GAME_VIEW_DATA_TASK`, like the backend. |
| `MOCK_JWT_SECRET` | `apimock-secret` | Secret used to sign tokens. |

## Users

| User | Password | Role |
| --- | --- | --- |
| `weewee` | `1234` | `ADMIN` |
| `eric` | `1234` | `USER` |
| `kakoshi` | `1234` | `USER` |
| `service` | none | `SERVICE` |

Login (`POST /api/auth` with Basic auth) returns real JWTs with the backend's claims (`username`, `mode`,
`activities`). Access tokens expire after 15 minutes and refresh tokens after 30 days.

Service accounts (`SERVICE` role) have no password, so they can't log in, and every other account needs one:
`POST`, `PUT` and `PATCH /credentials` answer `400 SERVICE_ACCOUNT_WITH_PASSWORD` or `400 PASSWORD_REQUIRED`
otherwise. An admin gets a service account's token, an access token that never expires, with
`POST /credentials/{user}/tokens` (`201 { "token": ... }`, `400 NOT_A_SERVICE_ACCOUNT` for other accounts).
Only the last one created for each account works.

Someone without an account requests one with `POST /registrations` (`{ "email": ... }`) and the service token. It
answers `202` whether or not the email was already there, and `503 TOO_MANY_REGISTRATIONS` once there are 100.
An admin lists them with `GET /registrations` and reviews one or several with `POST /registrations/approvals` and
`POST /registrations/rejections` (`{ "ids": [...] }`). Approving answers `202` with one operation for each and
the backend emails the link; here it is written to the console instead. An email containing `fail` fails to be sent.
The account is created with `POST /registrations/completion` (`{ "token", "userName", "password" }`) and the service
token, as a `USER`. The link lasts a week, works once and survives a rejected user name or password.

Whoever forgot their password asks for a link with `POST /credentials/password-reset` (`{ "email": ... }`) and the
service token. It always answers `202`, and does nothing if no account has that email or it asked less than 15 minutes
ago. The link lasts an hour and is written to the console. Of the seed users only `eric` has an email,
`eric@example.com`. The new password is set with `POST /credentials/password-reset/completion`
(`{ "token", "password" }`), which closes the user's sessions.

Someone logged in changes their own password with `POST /credentials/password-change`
(`{ "currentPassword", "newPassword" }`), which closes their sessions too. It answers `400 WRONG_PASSWORD` if the
current one isn't right.

A new password can't be a common one: the backend checks a long list and answers `400 COMMON_PASSWORD`, and here only
`password1`, `password123` and `qwerty123` get it.

Two fixed tokens skip the login: `mock-access-token` (as `weewee`) and `mock-service-token` (as `service`).

Each role's activities come from the backend's prod migrations (`resources/seed/roles.json`). After adding a
migration that changes activities, roles or subscriptions, regenerate the file with `npm run sync-roles`.

The role limits are the backend's: a `USER` can have 2 views per game with 10 entities each and follow 10 views per
game, an `ADMIN` has no limits and a `SERVICE` can't create or follow views.

## Seed data

| View | Game | Owner | Notes |
| --- | --- | --- | --- |
| `wow-classic-view` | WOW_CLASSIC | eric | `ERA_HARDCORE`. Real Blizzard data for 5 Soulseeker characters. |
| `lol-view` | LOL | weewee | LEC players, real Riot-derived data, featured. |
| `4aec2617-…` | LOL | kakoshi | 2 summoners, one with an alias. |
| `685567f7-…` | WOW | kakoshi | 6 characters, one with an alias, featured. |
| `cf73f057-…` | WOW_CLASSIC | kakoshi | `ERA_HARDCORE`. Synced 3 hours ago. |
| `7a1d5e3c-…` | WOW_CLASSIC | weewee | `ANNIVERSARY`. 2 Thunderstrike characters. |
| `9b1f3c2e-…` | WOW_FOREVER | eric | 3 characters. |
| `0c8e7a6b-…` | WOW_FOREVER | weewee | Guild view of `TSALAB`. |
| `3d2c1b0a-…` | WOW | eric | Unpublished, never synced. `tarjador` is only here, so it's never cached. |

WoW Classic and League of Legends data come from `resources/wow-classic-data.json`, `resources/lol-data.json` and
`resources/lol-cached-data.json` (an older snapshot, served by `/cached-data`). Other characters get generated
data that stays the same between syncs.

## WoW Classic modes

WoW Classic has several modes: `ANNIVERSARY`, `ERA` and `ERA_HARDCORE`.

- A `WOW_CLASSIC` view needs `"extraArguments": { "type": "wow_classic", "mode": "ERA_HARDCORE", "isGuild": false }`
  (`isGuild` is optional, `false` by default). Without it or with `"type": "wow"` it answers
  `400 CLASSIC_MODE_REQUIRED`; a missing or unknown `mode` is a malformed body (`400 BAD_REQUEST`). `WOW` and `WOW_FOREVER` keep `{ "type": "wow", "isGuild": ... }`. Guild rules are the
  same as for WoW. The mode can't be changed: `PUT` and `PATCH` don't edit `extraArguments`.
- WoW Classic entities carry their mode (`"mode": "ERA_HARDCORE"`, absent for retail WoW) and take the mode of their
  view, whatever the request says. The same name, realm and region in another mode is a different entity.
- `GET /entities?game=wow_classic` needs `mode=`; missing or unknown, it answers `400 BAD_REQUEST`.
- `POST /entities/exists` with `"game": "WOW_CLASSIC"` needs each entity's own `"mode"`; an entity without one (or
  with `DEFAULT`) answers `400 MISSING_MODE`.

## Guild views

- A guild view must be published: `"published": false` answers `400 GUILD_VIEW_MUST_BE_PUBLISHED` on `POST` and
  `PATCH` (in `PATCH`, an absent or `null` `published` is fine).
- A guild is tracked by at most one view per game, shared by its owners (views answer `owners`, a list). Creating the
  view of a tracked guild joins it: the `Operation` (`VIEW_OWNER_TO_BE_JOINED`) has the existing view as
  `resourceId`, and the user becomes one more owner. Joining counts towards the maximum number of views
  (`400 TOO_MANY_VIEWS`); an owner trying again gets `409 ALREADY_VIEW_OWNER` with the view id in `detail`, checked
  before the maximum. Guilds match case-insensitively by name, realm and region (WoW Forever: name and region; WoW
  Classic: also by mode).
- `GET /views/{id}/data` and `/cached-data` answer `group`: the guild the view tracks, as in
  `/entities/groups/exists`, or `null`. It has what `POST /views` needs to join the view from its link.
- `DELETE` of a guild view by one of its owners leaves it, as for any view (see Invitations); the last owner to leave
  also frees the guild.
- Guild views can't be edited, not even by admins: `PUT`, and `PATCH` with `name` or `entities`, answer
  `400 GUILD_VIEW_NOT_EDITABLE`. `PATCH` can still change `published` (to `true`) and `featured`.
- `/entities/exists/guild` answers `viewId`: the id of the view tracking the guild, or `null`. WoW Classic guilds need
  `realm` and a classic `mode` (`ANNIVERSARY`, `ERA` or `ERA_HARDCORE`); WoW and WoW Forever guilds take no `mode`.
- `POST /entities/groups/exists` is the same check with `game` required, answering `{ "group": ..., "viewId": ... }`. It
  replaces `/entities/exists/guild`, which is **deprecated** and stays until the frontend moves.

## Invitations

- `POST /views/{id}/invitations` (no body) by an owner answers `{ "token": "...", "expiresAt": "..." }`. The token
  lasts an hour and works once. It answers `404 NOT_FOUND`, `403 FORBIDDEN` (not an owner, also for admins),
  `400 GUILD_VIEW_NOT_INVITABLE` or `400 VIEW_NOT_PUBLISHED`, checked in that order.
- `POST /views/{id}/invitations/accept` with `{ "token": "..." }` answers the same `Operation` as joining a guild view
  (`VIEW_OWNER_TO_BE_JOINED`, `resourceId` the view). It answers `404 INVITATION_NOT_VALID` (expired, used, unknown or
  of another view), `409 ALREADY_VIEW_OWNER` or `400 TOO_MANY_VIEWS`, checked in that order; the last two don't use up
  the invitation. The join events carry `invitedBy`, and the user stops following the view.
- `DELETE` of a view by one of its owners leaves it (`VIEW_OWNER_TO_BE_LEFT`), and their pending invitations stop
  working; the last owner to leave deletes it. Someone with `delete any view` who isn't an owner deletes it for
  everyone (`VIEW_TO_BE_DELETED`).

## Followed views

- `PUT /views/{id}/follow` and `DELETE /views/{id}/follow` answer `204` with no body, and are done when they answer:
  there's no operation to poll. Following a view again also answers `204`; unfollowing one that isn't followed, or no
  longer exists, answers `404 VIEW_NOT_FOLLOWED`.
- Following answers `404 NOT_FOUND`, `400 GUILD_VIEW_NOT_FOLLOWABLE`, `400 VIEW_NOT_PUBLISHED`,
  `409 ALREADY_VIEW_OWNER` or `400 TOO_MANY_FOLLOWED_VIEWS`, checked in that order.
- `GET /views?followed=true` lists the views the user follows, also for an `ADMIN`. A view isn't listed while it's
  unpublished, and its followers lose it when it's deleted.
- In the seed, `eric` follows `4aec2617-…`.

## Simulating failures

Names in requests drive the paths that depend on third parties:

| The name contains | Effect |
| --- | --- |
| `fail` | The operation processing it ends `FAILED`, with the reason in `error`. |
| `notfound` | The character or guild doesn't exist: it's skipped in views, listed in `nonExisting` by `/entities/exists`, `/entities/exists/guild` returns `{ "guild": null, "viewId": null }` and `/entities/groups/exists` `{ "group": null, "viewId": null }`. |
| `unchecked` | `/entities/exists` lists it in `unchecked`. A new one in a view is left out of it and listed in the completed operation's `uncheckedEntities`. |
| `unavailable` | `/entities/exists/guild` and `/entities/groups/exists` answer `503 THIRD_PARTY_UNAVAILABLE`. |
| `unavailable`, `nodata`, `busy`, `syncing` | `/entities/sync` answers `503 THIRD_PARTY_UNAVAILABLE`, `404 ENTITY_WITHOUT_DATA`, `503 TOO_MANY_ENTITY_SYNCS` and `409 ENTITY_ALREADY_SYNCING`. A `notfound` answers `404 NOT_FOUND`. |

## Endpoints

All of them are under `/api` and need `Authorization: Bearer <access token>`, except `POST /auth` (Basic) and
`POST /auth/refresh` (Bearer refresh token). Without a valid token they answer `401` with an empty body.

| Method | Path | Activity |
| --- | --- | --- |
| POST | `/auth` | Basic auth |
| DELETE | `/auth` | `logout` |
| POST | `/auth/refresh` | refresh token |
| GET | `/views?game=&featured=&page=&limit=&include=metadata` | `get any views` or `get own views` |
| GET | `/views/{id}` | `get any view` or `get own view` |
| GET | `/views/{id}/data`, `/views/{id}/cached-data` | `get view data`, `get view cached data` |
| POST | `/views` | `create a view` (+ `feature view` to create it featured) |
| PUT, PATCH | `/views/{id}` | `edit any view` or `edit own view` (+ `feature view` to change `featured`) |
| POST | `/views/{id}/invitations` | `edit own view`, being an owner |
| POST | `/views/{id}/invitations/accept` | `create a view` |
| GET | `/views?followed=true&...` | `follow views` |
| PUT, DELETE | `/views/{id}/follow` | `follow views` |
| DELETE | `/views/{id}` | `delete any view` or `delete own view` |
| GET | `/operations/{id}` | `get any operation status`, or `get operation status` for your own |
| GET | `/operations?owner=&aggregateRoot=&operationId=&page=&limit=&include=metadata` | `get operations` |
| GET | `/operations/{id}/events` | `get operations` |
| GET | `/entities?game=&name=&...` | `search entity` |
| GET | `/entities/data?game=&name=&...` | `search entity` |
| GET | `/entities/search?game=&name=` (WoW and WoW Forever) | `search entity` |
| POST | `/entities/sync` | `search entity` |
| GET | `/entities/tracked?game=&name=&page=&limit=&include=metadata` | `get any entities` |
| DELETE | `/entities/{game}/{id}` | `delete any entity` |
| POST | `/entities/exists`, `/entities/exists/guild`, `/entities/groups/exists` | `check entities exist` |
| POST | `/tasks` | `run task`, or `run view sync task` for `CACHE_GAME_VIEW_DATA_TASK`, which then fails unless the caller owns the view |
| GET | `/tasks?type=`, `/tasks/{id}` | `get tasks`, `get task` (+ `get task errors` to include `error`) |
| GET, POST | `/credentials` | `get any credentials`, `create credentials` |
| GET | `/credentials/{user}` | `get any credentials roles`, or `get own credentials roles` for yourself |
| PUT, PATCH, DELETE | `/credentials/{user}` | `edit credentials`, `patch credentials`, `delete credentials` |
| POST | `/credentials/password-change` | `change own password` |
| POST | `/credentials/{user}/tokens` | `create credential tokens` |
| GET | `/roles`, `/roles/{role}` | `get any roles` |
| PUT | `/roles/{role}` | `add activity to role` |
| GET | `/activities` | `get any activities` |
| GET | `/subscriptions` | `get event subscriptions` |
| POST | `/subscriptions/{name}/retry`, `/subscriptions/{name}/skip` | `manage event subscriptions` |
| GET | `/skipped-events` | `get skipped events` |
| GET | `/sources/wow/static` | `get wow static data` |

Things that behave like the backend and can surprise:

- **Strict bodies:** unknown fields, missing fields, wrong types and unknown `type` discriminators answer
  `400 BAD_REQUEST`. A body without `Content-Type: application/json` answers `415`.
- **Asynchronous writes:** creating, editing, patching and deleting a view returns an operation
  (`{ id, type, resourceId? }`), not the view. Only creation has `resourceId`, which is the new view's id. Poll
  `GET /operations/{id}` until the status is `COMPLETED` or `FAILED`.
- **Omitted fields:** optional fields that are `null` are left out of responses, e.g. `lastSyncedAt` and
  `extraArguments` on views, `retryAfter` on tasks, `error` on operations.
- **Task errors:** a failed task has `error` (`{ arguments, detail }`: the arguments it ran with, or `null`, and
  the failure message) only for callers with `get task errors` (`ADMIN`). For everyone else the key is omitted.
- **Skipped events:** events the subscriptions can't deserialize are skipped and listed by `GET /skipped-events`
  (newest `version` first, `data` is the raw stored JSON as a string). Their operation is `FAILED` with no `error`.
  The seed has two: a `requestToBeSynced` on `/entity/3` started by `service` and a `viewToBeCreated` on a view of `eric`.
  Events skipped with `POST /subscriptions/{name}/skip` are not listed: only their operation shows it, `FAILED` with
  the skip reason as `error`.
- **Subscriptions:** `WAITING` subscriptions process every new event at once, so they have no pending events. The
  seed has `sync-wow` `FAILED` (`Read timed out`) at the pending sync of `/entity/-1` (version 1258) and
  `sync-wow-forever` `RUNNING` with 3 pending events; they stay behind while new events pile up. Retry and skip
  answer `409 SUBSCRIPTION_NOT_FAILED` unless the subscription is `FAILED`; both leave it `WAITING` and caught up.
  Retry doesn't complete the failed event's operation, which stays `PENDING`.
- **Normalized names:** WoW and WoW Forever names (and surnames) are lowercased.
- **Operation events:** every operation is a chain of events (`viewToBeCreated` → `viewCreated` →
  `viewSyncCompleted`, `requestToBeSynced` → `entitySyncCompleted`, ...) where `causedBy` is the version of the event
  that produced it. A failure ends in `operationFailed` with `data.error`. `GET /operations` lists them newest first
  (`aggregateRoot` is a prefix filter). The seed has operations of every user, a failed edit, a pending sync and a
  branched patch on `9b1f3c2e-…` (`viewPatched` caused both `operationFailed` and `viewSyncCompleted`, so it's
  `COMPLETED`).
- **Stale entity data:** `GET /entities` returns cached data. If the data is older than 15 minutes, or missing, it
  also returns a sync operation.
