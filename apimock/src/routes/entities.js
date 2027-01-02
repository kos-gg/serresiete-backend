// /entities, mirroring entities/EntitiesRoutes.kt, EntitiesController.kt and EntitiesService.getOrSync.
const express = require('express');
const config = require('../config');
const A = require('../activities');
const { requireAccessToken, ensure } = require('../auth');
const { Problems, sendProblem } = require('../problems');
const { receive } = require('../schema');
const { startOperation, failIfRequested } = require('../operations');
const { isNotFound } = require('../store');
const { groupJson } = require('../generators');
const {
  GAMES, GAME_NAMES, gameFromParam, isBlizzardRegion, schemas, normalize, withMode, belongsTo, hasValidRegion, missesSurname,
  toEntityResponse, entityJson, isWowClassicMode,
} = require('../games');
const { positiveInt } = require('../query');

// parametersToEntityRequest: messages print Kotlin's "null" for missing params.
const str = (v) => (v === undefined ? 'null' : v);

const entityRequestFromQuery = (q) => {
  const game = gameFromParam(q.game);
  const { name, region, realm, surname, tag } = q;
  let request;
  if (game === 'WOW') {
    if (name === undefined || realm === undefined || region === undefined) {
      throw Problems.badRequest(`Incorrect search parameters for wow entity: name: ${str(name)}, realm: ${str(realm)}, region: ${str(region)}`);
    }
    request = { type: 'wow', name, region, realm };
  } else if (game === 'WOW_CLASSIC') {
    const { mode } = q;
    if (name === undefined || realm === undefined || region === undefined || !isWowClassicMode(mode)) {
      throw Problems.badRequest(`Incorrect search parameters for wow classic entity: name: ${str(name)}, realm: ${str(realm)}, region: ${str(region)}, mode: ${str(mode)}`);
    }
    request = { type: 'wow', name, region, realm, mode };
  } else if (game === 'WOW_FOREVER') {
    if (name === undefined || surname === undefined || region === undefined) {
      throw Problems.badRequest(`Incorrect search parameters for wow forever entity: name: ${str(name)}, surname: ${str(surname)}, region: ${str(region)}`);
    }
    request = { type: 'wow_forever', name, surname, region };
  } else if (game === 'LOL') {
    if (name === undefined || tag === undefined) {
      throw Problems.badRequest(`Incorrect search parameters for lol entity: name: ${str(name)}, tag: ${str(tag)}`);
    }
    request = { type: 'lol', name, tag };
  } else {
    throw Problems.badRequest(`Unknown Game: ${str(q.game)}`);
  }
  if (!hasValidRegion(request)) {
    throw Problems.badRequest(`Invalid region for ${q.game} entity, must be one of eu, us, kr, tw`);
  }
  return { request: normalize(request), game };
};

module.exports = (store) => {
  const router = express.Router();
  router.use('/entities', requireAccessToken(store));

  router.get('/entities', (req, res) => {
    const { request, game } = entityRequestFromQuery(req.query);
    ensure(req, A.searchEntity);

    const entity = store.findEntity(game, request);
    const snapshot = entity && store.latestData(game, entity.id);
    const stale = !snapshot || snapshot.inserted.getTime() + config.staleDataMinutes * 60000 < Date.now();
    const operation = stale
      ? startOperation(store, {
          type: 'requestToBeSynced',
          data: { request, game },
          aggregateRoot: `/entity/${entity ? entity.id : -1}`,
          owner: req.user.name,
          // Unknown characters are simply not inserted; the operation still completes.
          apply: () => {
            failIfRequested([request.name]);
            const resolved = store.resolveEntity(game, request);
            if (resolved) store.syncEntity(game, resolved);
            return ['entitySyncCompleted', { request, game }];
          },
        })
      : null;
    res.json({ data: snapshot ? snapshot.data : null, operation });
  });

  const syncedEntity = ({ data, inserted }) => ({ data, lastSyncedAt: inserted.toISOString() });

  // The saved data of an entity and when it was synced. Never starts a sync.
  router.get('/entities/data', (req, res) => {
    const { request, game } = entityRequestFromQuery(req.query);
    ensure(req, A.searchEntity);
    const entity = store.findEntity(game, request);
    const snapshot = entity && store.latestData(game, entity.id);
    if (!snapshot) throw Problems.notFound(request.name);
    res.json(syncedEntity(snapshot));
  });

  // Syncs a character before answering, after the delay of an operation. Fails by name, like the rest of the mock.
  router.post('/entities/sync', (req, res) => {
    const body = receive(req, schemas.syncEntityRequest);
    const request = normalize(body.entity);
    ensure(req, A.searchEntity);
    if (body.game !== 'WOW' && body.game !== 'WOW_FOREVER') {
      throw Problems.badRequest(`Entities can't be synced on demand for ${GAMES[body.game].param}`);
    }
    if (!belongsTo(request, body.game)) throw Problems.entitiesDoNotMatchGame();
    if (!hasValidRegion(request)) throw Problems.invalidRegion();
    if (missesSurname(request)) throw Problems.missingSurname();
    if (request.name.includes('syncing')) throw Problems.entityAlreadySyncing();
    if (request.name.includes('busy')) throw Problems.tooManyEntitySyncs();

    store.schedule(() => {
      if (request.name.includes('unavailable')) return sendProblem(res, Problems.thirdPartyUnavailable());
      const entity = store.resolveEntity(body.game, request);
      if (!entity) return sendProblem(res, Problems.notFound(request.name));
      if (request.name.includes('nodata')) return sendProblem(res, Problems.entityWithoutData(request.name));
      const saved = store.latestData(body.game, entity.id);
      if (!saved || saved.inserted.getTime() + config.staleDataMinutes * 60000 < Date.now()) store.syncEntity(body.game, entity);
      return res.json(syncedEntity(store.latestData(body.game, entity.id)));
    }, config.operationDelayMs);
  });

  const SUMMARY_FIELDS = { WOW: ['class', 'score'], WOW_FOREVER: ['characterClass', 'level', 'ruleset'] };

  // What a search answers of a character: its identity and a summary of its latest data, null if it has none.
  const searchedEntity = (game) => (entity) => {
    const data = store.latestData(game, entity.id)?.data;
    const summary = data ? Object.fromEntries(SUMMARY_FIELDS[game].map((field) => [field, data[field]])) : null;
    return { type: entity.type, ...toEntityResponse(entity), summary };
  };

  // Up to 10 tracked characters whose name starts with the text, shortest name first. For WoW Forever, the first word is
  // the start of the name and the rest the start of the surname.
  router.get('/entities/search', (req, res) => {
    const game = gameFromParam(req.query.game);
    if (!game) throw Problems.invalidQueryParameter('game', str(req.query.game), GAME_NAMES.map((g) => GAMES[g].param));
    if (req.query.name === undefined) throw Problems.badRequest('Name is required to search entities');
    const name = String(req.query.name).trim().toLowerCase();
    ensure(req, A.searchEntity);
    if (game !== 'WOW' && game !== 'WOW_FOREVER') throw Problems.badRequest(`Entities can't be searched by name for ${GAMES[game].param}`);
    if (name.length < 2) throw Problems.badRequest('Name must have at least 2 letters');
    const [first, ...rest] = game === 'WOW_FOREVER' ? name.split(' ') : [name];
    const surname = rest.join(' ').trim();
    const shortest = (a = '', b = '') => a.length - b.length || a.localeCompare(b);
    const records = [...store.entities[game].values()]
      .filter((e) => e.name.startsWith(first) && (e.surname ?? '').startsWith(surname))
      .sort((a, b) => shortest(a.name, b.name) || shortest(a.surname, b.surname) || a.id - b.id)
      .slice(0, 10)
      .map(searchedEntity(game));
    res.json({ records });
  });

  // Every tracked entity of a game with its last cache time and how many views include it.
  // Never cached first, then the oldest cache first, ties by id.
  router.get('/entities/tracked', (req, res) => {
    const q = req.query;
    const game = gameFromParam(q.game);
    if (!game) throw Problems.invalidQueryParameter('game', str(q.game), GAME_NAMES.map((g) => GAMES[g].param));
    const page = positiveInt('page', q.page);
    const limit = positiveInt('limit', q.limit);
    const includeMetadata = q.include === 'metadata';
    const name = q.name === undefined ? null : String(q.name).toLowerCase();
    ensure(req, A.getAnyEntities);

    const views = [...store.views.values()].filter((v) => v.game === game);
    const all = [...store.entities[game].values()]
      .filter((e) => name === null || e.name.toLowerCase().includes(name))
      .map((e) => ({
        entity: e,
        lastCachedAt: store.latestData(game, e.id)?.inserted ?? null,
        views: views.filter((v) => v.entities.some(({ id }) => id === e.id)).length,
      }))
      .sort((a, b) => (a.lastCachedAt?.getTime() ?? -Infinity) - (b.lastCachedAt?.getTime() ?? -Infinity)
        || a.entity.id - b.entity.id);
    const records = limit ? all.slice(((page ?? 1) - 1) * limit, (page ?? 1) * limit) : all;
    const body = {
      records: records.map(({ entity, lastCachedAt, views: count }) => ({
        entity: entityJson(entity),
        ...(lastCachedAt && { lastCachedAt: lastCachedAt.toISOString() }),
        views: count,
      })),
    };
    if (includeMetadata) return res.json({ metadata: { totalCount: all.length }, ...body });
    return res.json(body);
  });

  // Deletes a tracked entity and its cached data, unless a view (of any owner) still includes it.
  router.delete('/entities/:game/:id', (req, res) => {
    const game = gameFromParam(req.params.game);
    if (!game) throw Problems.invalidQueryParameter('game', req.params.game, GAME_NAMES.map((g) => GAMES[g].param));
    if (!/^[+-]?\d+$/.test(req.params.id)) throw Problems.notFound(req.params.id);
    const id = Number(req.params.id);
    ensure(req, A.deleteAnyEntity);

    if (!store.entities[game].has(id)) throw Problems.notFound(req.params.id);
    const views = [...store.views.values()].filter((v) => v.game === game && v.entities.some((e) => e.id === id)).length;
    if (views > 0) throw Problems.entityInUse(views);
    store.entities[game].delete(id);
    store.dataCache.delete(`${game}:${id}`);
    res.status(204).end();
  });

  router.post('/entities/exists', (req, res) => {
    const body = receive(req, schemas.entitiesExistRequest);
    ensure(req, A.checkEntitiesExist);
    const isClassic = body.game === 'WOW_CLASSIC';
    const entities = body.entities.map((e) => (isClassic ? normalize(e) : withMode(normalize(e), null)));
    if (!entities.every((e) => belongsTo(e, body.game))) throw Problems.entitiesDoNotMatchGame();
    if (!entities.every(hasValidRegion)) throw Problems.invalidRegion();
    if (entities.some(missesSurname)) throw Problems.missingSurname();
    if (isClassic && !entities.every((e) => isWowClassicMode(e.mode))) throw Problems.missingMode();

    const tracked = (e) => store.findEntity(body.game, e);
    const unchecked = entities.filter((e) => !tracked(e) && e.name.toLowerCase().includes('unchecked'));
    const exist = entities.filter((e) => tracked(e) || (!isNotFound(e.name) && !unchecked.includes(e)));
    const nonExisting = entities.filter((e) => !exist.includes(e) && !unchecked.includes(e));
    res.json({
      exist: exist.map(toEntityResponse),
      nonExisting: nonExisting.map(toEntityResponse),
      unchecked: unchecked.map(toEntityResponse),
    });
  });

  // Mirrors EntitiesController.groupExists, shared by /entities/exists/guild and /entities/groups/exists: the group and the view
  // tracking it, or { group: null, viewId: null } when the game's API doesn't know it.
  const lookupGroup = (req, body, game) => {
    const name = body.name.toLowerCase();
    const realm = body.realm ?? null;
    const mode = body.mode ?? null;
    ensure(req, A.checkEntitiesExist);
    if (!isBlizzardRegion(body.region)) throw Problems.invalidRegion();
    if (game === 'WOW' && realm === null) throw Problems.badRequest('Realm is required to check a wow guild');
    if (game === 'WOW' && mode !== null) throw Problems.badRequest('Wow guilds have no mode');
    if (game === 'WOW_FOREVER' && realm !== null) throw Problems.badRequest('Wow forever guilds have no realm');
    if (game === 'WOW_FOREVER' && mode !== null) throw Problems.badRequest('Wow forever guilds have no mode');
    if (game === 'WOW_CLASSIC' && realm === null) throw Problems.badRequest('Realm is required to check a wow classic guild');
    if (game === 'WOW_CLASSIC' && !isWowClassicMode(mode)) {
      throw Problems.badRequest('A wow classic mode is required to check a wow classic guild');
    }
    if (game === 'LOL') throw Problems.badRequest("Guild existence can't be checked for lol");
    const viewId = store.guildViewId(game, { name, region: body.region, realm, ...(mode && { mode }) });
    if (!viewId && name.includes('unavailable')) throw Problems.thirdPartyUnavailable();
    if (!viewId && isNotFound(name)) return { group: null, viewId: null };
    return { group: groupJson(game, { name, region: body.region, realm, mode }), viewId };
  };

  router.post('/entities/exists/guild', (req, res) => {
    const body = receive(req, schemas.guildExistsRequest);
    const { group, viewId } = lookupGroup(req, body, body.game ?? 'WOW');
    return res.json({ guild: group, viewId });
  });

  router.post('/entities/groups/exists', (req, res) => {
    const body = receive(req, schemas.groupExistsRequest);
    return res.json(lookupGroup(req, body, body.game));
  });

  return router;
};
