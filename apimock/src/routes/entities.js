// /entities, mirroring entities/EntitiesRoutes.kt, EntitiesController.kt and DataCacheService.getOrSync.
const express = require('express');
const config = require('../config');
const A = require('../activities');
const { requireAccessToken, ensure } = require('../auth');
const { Problems } = require('../problems');
const { receive } = require('../schema');
const { startOperation, failIfRequested } = require('../operations');
const { isNotFound, syncSubscription } = require('../store');
const { blizzardId } = require('../generators');
const {
  GAMES, GAME_NAMES, gameFromParam, isBlizzardRegion, schemas, normalize, withMode, belongsTo, hasValidRegion, missesSurname,
  toEntityResponse, entityJson, WOW_CLASSIC_MODES, isWowClassicMode,
} = require('../games');
const { positiveInt } = require('../query');

// parametersToEntityRequest: messages print Kotlin's "null" for missing params.
const str = (v) => (v === undefined ? 'null' : v);
const modesHint = `\nallowed modes: [${WOW_CLASSIC_MODES.join(', ')}]`;
const ensureClassicMode = (game, mode) => {
  if (game === 'WOW_CLASSIC' && !isWowClassicMode(mode)) {
    throw Problems.badRequest(`Incorrect parameters for wow classic entities: mode: ${mode ?? 'null'}${modesHint}`);
  }
};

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
      throw Problems.badRequest(`Incorrect search parameters for wow classic entity: name: ${str(name)}, realm: ${str(realm)}, region: ${str(region)}, mode: ${str(mode)}${modesHint}`);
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
          type: 'REQUEST_TO_BE_SYNCED',
          aggregateRoot: `/entity/${entity ? entity.id : -1}`,
          owner: req.user.name,
          subscription: syncSubscription(game),
          syncSubscription: 'entities',
          // Unknown characters are simply not inserted; the operation still completes.
          apply: () => {
            failIfRequested([request.name]);
            const resolved = store.resolveEntity(game, request);
            if (resolved) store.syncEntity(game, resolved);
          },
        })
      : null;
    res.json({ data: snapshot ? snapshot.data : null, operation });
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
    ensureClassicMode(body.game, body.mode);
    const mode = body.game === 'WOW_CLASSIC' ? body.mode : null;
    const entities = body.entities.map((e) => withMode(normalize(e), mode));
    if (!entities.every((e) => belongsTo(e, body.game))) throw Problems.entitiesDoNotMatchGame();
    if (!entities.every(hasValidRegion)) throw Problems.invalidRegion();
    if (entities.some(missesSurname)) throw Problems.missingSurname();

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

  router.post('/entities/exists/guild', (req, res) => {
    const body = receive(req, schemas.guildExistsRequest);
    const name = body.name.toLowerCase();
    const game = body.game ?? 'WOW';
    const realm = body.realm ?? null;
    ensure(req, A.checkEntitiesExist);
    if (!isBlizzardRegion(body.region)) throw Problems.invalidRegion();
    if (game === 'WOW' && realm === null) throw Problems.badRequest('Realm is required to check a wow guild');
    if (game === 'WOW_FOREVER' && realm !== null) throw Problems.badRequest('Wow forever guilds have no realm');
    if (game === 'WOW_CLASSIC' || game === 'LOL') {
      throw Problems.badRequest(`Guild existence can't be checked for ${game === 'WOW_CLASSIC' ? 'wow_classic' : 'lol'}`);
    }
    if (name.includes('unavailable')) throw Problems.thirdPartyUnavailable();
    if (isNotFound(name)) return res.json({ guild: null });
    const id = blizzardId(`guild-${game}-${name}-${body.region}-${realm}`);
    const guild = game === 'WOW'
      ? { type: 'wow', name, realm, region: body.region, blizzardId: id }
      : { type: 'wow_forever', name, region: body.region, blizzardId: id };
    return res.json({ guild });
  });

  return router;
};
