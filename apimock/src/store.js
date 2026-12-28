// In-memory state of the mock, rebuilt from resources/seed on start (and on POST /mock/reset).
const crypto = require('crypto');
const path = require('path');
const config = require('./config');
const { GAME_NAMES, sameEntity, sameGuild, normalize, withMode } = require('./games');
const { generateData, lolSummoner, blizzardId, guildRoster } = require('./generators');

const seedDir = path.join(__dirname, '..', 'resources', 'seed');
const lolFixture = require(path.join(__dirname, '..', 'resources', 'lol-data.json')).data;

// Conventions to exercise failure paths from a client (documented in the README):
// a character/guild whose name contains "notfound" doesn't exist in the game's API,
// "unchecked" can't be checked, "unavailable" makes the third party unavailable,
// and "fail" makes the operation processing it fail.
const NOT_FOUND = 'notfound';
const isNotFound = (name) => name.toLowerCase().includes(NOT_FOUND);

const minutesAgo = (m) => new Date(Date.now() - m * 60000);

class Store {
  constructor() {
    this.timers = new Set();
    this.reset();
  }

  reset() {
    this.timers.forEach(clearTimeout);
    this.timers.clear();
    // Re-read seed files so edits apply on reset without restarting.
    const roles = readJson('roles.json');
    const seed = readJson('seed.json');

    this.activities = new Set(roles.activities);
    this.roleActivities = Object.fromEntries(Object.entries(roles.roles).map(([r, a]) => [r, new Set(a)]));
    this.users = new Map(seed.users.map((u) => [u.userName, { userName: u.userName, password: u.password, roles: [...u.roles], email: u.email }]));
    this.staticTokens = new Map(Object.entries(seed.staticTokens));
    this.refreshTokens = new Map();
    this.serviceTokens = new Map();
    this.registrations = new Map();
    this.passwordResets = new Map();
    this.sentLinks = new Map();
    this.entities = Object.fromEntries(GAME_NAMES.map((g) => [g, new Map()]));
    this.nextEntityId = 1;
    this.dataCache = new Map();
    this.views = new Map();
    this.operations = new Map(seed.operations.map((op) => [op.id, {
      ...op, events: op.events.map(({ minutesAgo: m, ...e }) => ({ ...e, timestamp: minutesAgo(m) })),
    }]));
    this.tasks = new Map();

    for (const v of seed.views) this.seedView(v);
    for (const t of seed.tasks) {
      const id = crypto.randomUUID();
      this.tasks.set(id, { id, type: t.type, status: t.status, inserted: minutesAgo(t.minutesAgo), error: t.error });
    }
    this.skippedEvents = seed.skippedEvents.map(({ minutesAgo: m, ...e }) => ({ ...e, skippedAt: minutesAgo(m) }));
    for (const e of this.skippedEvents) {
      this.operations.set(e.operationId, { id: e.operationId, aggregateRoot: e.aggregateRoot, owner: e.owner, events: [
        { version: e.version, eventType: e.eventType, causedBy: null, timestamp: e.skippedAt, data: JSON.parse(e.data) },
        { version: e.version + 1, eventType: 'operationFailed', causedBy: e.version, timestamp: e.skippedAt,
          data: { type: 'com.kos.eventsourcing.events.OperationFailedEvent', operationId: e.operationId } },
      ] });
    }
    this.eventVersion = Math.max(...[...this.operations.values()].flatMap((op) => op.events.map((e) => e.version)));
    this.subscriptions = Object.fromEntries(roles.subscriptions.map((name) => {
      const { minutesAgo: m = 0, ...state } = seed.subscriptions[name] ?? { status: 'WAITING', version: this.eventVersion };
      return [name, { lastError: null, ...state, time: minutesAgo(m) }];
    }));
  }

  seedView(v) {
    let requests = v.entities ?? [];
    if (v.entitiesFromLolFixture) requests = lolFixture.map((d) => ({ type: 'lol', name: d.summonerName, tag: d.summonerTag }));
    if (v.guild) requests = guildRoster(v.game, v.guild);
    const synced = v.lastSyncedMinutesAgo !== undefined ? minutesAgo(v.lastSyncedMinutesAgo) : null;
    const entities = requests.map((req) => {
      const entity = this.resolveEntity(v.game, withMode(normalize(req), v.mode));
      if (synced) this.syncEntity(v.game, entity, synced);
      return { id: entity.id, alias: req.alias ?? null };
    });
    this.views.set(v.id, {
      id: v.id,
      name: v.name,
      owners: v.owners ?? [v.owner],
      followers: v.followers ?? [],
      invitations: [],
      published: v.published,
      featured: v.featured,
      game: v.game,
      entities,
      extraArguments: seedExtraArguments(v),
      guild: v.guild ?? null,
      lastSyncedAt: synced,
    });
  }

  guildViewId(game, guild) {
    const view = [...this.views.values()].find((v) => v.game === game && v.guild && sameGuild(game, v.guild, guild));
    return view?.id ?? null;
  }

  // --- Users & permissions ---------------------------------------------------------------------

  activitiesOf(userName) {
    const user = this.users.get(userName);
    if (!user) return [];
    return [...new Set(user.roles.flatMap((r) => [...(this.roleActivities[r] ?? [])]))];
  }

  // --- Entities --------------------------------------------------------------------------------

  findEntity(game, request) {
    for (const entity of this.entities[game].values()) if (sameEntity(request, entity)) return entity;
    return null;
  }

  // Returns the tracked entity for a request, creating it as the game's API would. Null when the
  // character doesn't exist in the game ("notfound" convention).
  resolveEntity(game, request) {
    const existing = this.findEntity(game, request);
    if (existing) return existing;
    if (isNotFound(request.name)) return null;
    const id = this.nextEntityId++;
    let entity;
    if (request.type === 'wow') {
      const idKey = [game, request.mode, request.name, request.realm, request.region].filter(Boolean).join('-');
      entity = { type: 'wow', id, name: request.name, region: request.region, realm: request.realm,
        blizzardId: request.blizzardId ?? blizzardId(idKey) };
      if (request.mode) entity.mode = request.mode;
    } else if (request.type === 'wow_forever') {
      entity = { type: 'wow_forever', id, name: request.name, surname: request.surname ?? '', region: request.region,
        blizzardId: request.blizzardId ?? blizzardId(`${game}-${request.name}-${request.surname}-${request.region}`) };
    } else {
      entity = { type: 'lol', id, name: request.name, tag: request.tag, ...lolSummoner(request.name, request.tag) };
    }
    this.entities[game].set(id, entity);
    return entity;
  }

  // Stores a new data snapshot for the entity. The first sync also stores an older snapshot so
  // /cached-data (oldest first) and /data (newest) can differ.
  syncEntity(game, entity, at = new Date()) {
    const key = `${game}:${entity.id}`;
    const snapshots = this.dataCache.get(key) ?? [];
    if (snapshots.length === 0) {
      snapshots.push({ inserted: new Date(at.getTime() - 60 * 60000), data: generateData(game, entity, { older: true }) });
    }
    snapshots.push({ inserted: at, data: generateData(game, entity) });
    this.dataCache.set(key, snapshots.slice(-2));
  }

  latestData(game, entityId) {
    const snapshots = this.dataCache.get(`${game}:${entityId}`);
    return snapshots ? snapshots[snapshots.length - 1] : null;
  }

  oldestData(game, entityId) {
    const snapshots = this.dataCache.get(`${game}:${entityId}`);
    return snapshots ? snapshots[0] : null;
  }

  // --- Async work ------------------------------------------------------------------------------

  schedule(fn, delayMs) {
    const timer = setTimeout(() => {
      this.timers.delete(timer);
      fn();
    }, delayMs);
    timer.unref?.();
    this.timers.add(timer);
  }

  // WAITING subscriptions process every new event right away; RUNNING and FAILED ones stay behind.
  eventStored(version) {
    for (const sub of Object.values(this.subscriptions)) {
      if (sub.status === 'WAITING') Object.assign(sub, { version, time: new Date() });
    }
  }

  eventsAfter(version) {
    return [...this.operations.values()]
      .flatMap((op) => op.events.filter((e) => e.version > version).map((event) => ({ op, event })))
      .sort((a, b) => a.event.version - b.event.version);
  }
}

const seedExtraArguments = (v) => {
  if (v.mode) return { type: 'wow_classic', mode: v.mode, isGuild: !!v.guild };
  return v.guild ? { type: 'wow', isGuild: true } : null;
};

const readJson = (file) => JSON.parse(require('fs').readFileSync(path.join(seedDir, file), 'utf8'));

module.exports = { Store, isNotFound };
