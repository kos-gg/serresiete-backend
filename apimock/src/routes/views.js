// /views, mirroring views/ViewsRoutes.kt, ViewsController.kt and ViewsService.kt.
const crypto = require('crypto');
const express = require('express');
const A = require('../activities');
const { requireAccessToken, can, ensure } = require('../auth');
const { Problems } = require('../problems');
const { receive } = require('../schema');
const { startOperation, failIfRequested } = require('../operations');
const { guildRoster } = require('../generators');
const {
  GAMES, GAME_NAMES, gameFromParam, ROLE_LIMITS, schemas, normalize, withMode, belongsTo, hasValidRegion,
  missesSurname, hasSurname, entityJson, isWowClassicMode,
} = require('../games');
const { positiveInt } = require('../query');

// SimpleView JSON (field order and omitted nulls as the backend).
const simpleViewJson = (v) => {
  const json = {
    id: v.id,
    name: v.name,
    owner: v.owner,
    published: v.published,
    entitiesIds: v.entities.map((e) => e.id),
    game: v.game,
    featured: v.featured,
  };
  if (v.extraArguments) json.extraArguments = v.extraArguments;
  if (v.lastSyncedAt) json.lastSyncedAt = v.lastSyncedAt.toISOString();
  return json;
};

module.exports = (store) => {
  const router = express.Router();
  router.use('/views', requireAccessToken(store));

  const getView = (id) => {
    const view = store.views.get(id);
    if (!view) throw Problems.notFound(id);
    return view;
  };

  const viewJson = (v) => {
    const { entitiesIds, ...simple } = simpleViewJson(v);
    const entities = v.entities
      .map(({ id, alias }) => {
        const entity = store.entities[v.game].get(id);
        return entity ? { ...entityJson(entity), alias } : null;
      })
      .filter(Boolean);
    const { id, name, owner, published, game, featured, ...rest } = simple;
    return { id, name, owner, published, entities, game, featured, ...rest };
  };

  // --- Limits and validations (ViewsService) --------------------------------------------------

  const maxFor = (owner, key) => {
    const roles = store.users.get(owner)?.roles ?? [];
    if (roles.length === 0) throw Problems.userWithoutRoles();
    return Math.max(...roles.map((r) => ROLE_LIMITS[r][key]));
  };
  const ensureMaxViews = (owner, game) => {
    const own = [...store.views.values()].filter((v) => v.owner === owner && v.game === game).length;
    if (own >= maxFor(owner, 'maxViews')) throw Problems.tooManyViews();
  };
  const ensureMaxEntities = (owner, entities) => {
    const max = maxFor(owner, 'maxEntities');
    if (entities && entities.length > max) throw Problems.tooManyEntities();
  };
  const MAX_ALIAS_LENGTH = 48;
  const trimAlias = (req) => (typeof req.alias === 'string' ? { ...req, alias: req.alias.trim() || null } : req);
  const ensureEntities = (entities, game) => {
    if (!(entities ?? []).every((e) => belongsTo(e, game))) throw Problems.entitiesDoNotMatchGame();
    if (!(entities ?? []).every(hasValidRegion)) throw Problems.invalidRegion();
    if ((entities ?? []).some((e) => (e.alias?.length ?? 0) > MAX_ALIAS_LENGTH)) throw Problems.aliasTooLong();
  };
  const ensureSurnames = (entities) => {
    if ((entities ?? []).some(missesSurname)) throw Problems.missingSurname();
  };
  const ensureExtraArgumentsType = ({ game, extraArguments }) => {
    if (game === 'WOW_CLASSIC') {
      if (extraArguments?.type !== 'wow_classic' || !isWowClassicMode(extraArguments.mode)) throw Problems.classicModeRequired();
    } else if (extraArguments?.type === 'wow_classic') throw Problems.extraArgumentsWrongType();
  };
  const ensureRequest = (request) => {
    ensureExtraArgumentsType(request);
    const extra = request.extraArguments;
    if (extra && request.game !== 'LOL' && extra.isGuild && request.entities.length !== 1) {
      throw Problems.guildViewMoreThanOneEntity();
    }
    if (extra?.isGuild) {
      if (request.entities.some(hasSurname)) throw Problems.guildSurnameNotAllowed();
    } else ensureSurnames(request.entities);
  };
  const ensureGuildViewPublished = (published) => {
    if (published === false) throw Problems.guildViewMustBePublished();
  };
  const ensureGuildNotTracked = (game, guild) => {
    const viewId = store.guildViewId(game, guild);
    if (viewId) throw Problems.guildAlreadyTracked(viewId);
  };
  const isGuildView = (view) => !!view.extraArguments?.isGuild;

  // Resolves requests into view entities (unknown characters are skipped, like the backend).
  // A guild view tracks every member of the guild's roster.
  const gameApiCantCheck = (r) => r.name.toLowerCase().includes('unchecked');

  const resolveViewEntities = (game, mode, requests, isGuild, op) => {
    failIfRequested(requests.map((r) => r.name));
    const expanded = (isGuild ? guildRoster(game, requests[0]) : requests).map((r) => withMode(r, mode));
    const unchecked = expanded.filter((r) => !store.findEntity(game, r) && gameApiCantCheck(r));
    op.unchecked = unchecked;
    return expanded
      .filter((r) => !unchecked.includes(r))
      .map((req) => ({ entity: store.resolveEntity(game, req), alias: req.alias ?? null }))
      .filter(({ entity }) => entity)
      .map(({ entity, alias }) => ({ id: entity.id, alias }));
  };

  const modeOf = (view) => view.extraArguments?.mode;
  const uncheckedOf = (op) => (op.unchecked?.length ? { unchecked: op.unchecked } : {});
  const viewEventData = (v) => ({
    id: v.id, name: v.name, entities: v.entities.map((e) => e.id), published: v.published, game: v.game, featured: v.featured,
  });

  const syncView = (viewId) => {
    const view = store.views.get(viewId);
    if (view) {
      const now = new Date();
      view.entities.forEach(({ id }) => {
        const entity = store.entities[view.game].get(id);
        if (entity) store.syncEntity(view.game, entity, now);
      });
      view.lastSyncedAt = now;
    }
    return ['viewSyncCompleted', { viewId }];
  };

  // --- Routes ---------------------------------------------------------------------------------

  router.get('/views', (req, res) => {
    const q = req.query;
    let game = null;
    if (q.game !== undefined) {
      game = gameFromParam(q.game);
      if (!game) throw Problems.invalidQueryParameter('game', q.game, GAME_NAMES.map((g) => GAMES[g].param));
    }
    const featured = typeof q.featured === 'string' && q.featured.toLowerCase() === 'true';
    const page = positiveInt('page', q.page);
    const limit = positiveInt('limit', q.limit);
    const includeMetadata = q.include === 'metadata';

    let owner = null;
    if (!can(req, A.getAnyViews)) {
      ensure(req, A.getOwnViews);
      owner = req.user.name;
    }
    const all = [...store.views.values()].filter(
      (v) => (!featured || v.featured) && (!game || v.game === game) && (!owner || v.owner === owner)
    );
    const records = limit ? all.slice(((page ?? 1) - 1) * limit, (page ?? 1) * limit) : all;
    const body = { records: records.map(simpleViewJson) };
    if (includeMetadata) return res.json({ metadata: { totalCount: all.length }, ...body });
    return res.json(body);
  });

  router.get('/views/:id', (req, res) => {
    const view = getView(req.params.id);
    if (!((view.owner === req.user.name && can(req, A.getOwnView)) || can(req, A.getAnyView))) throw Problems.forbidden();
    res.json(viewJson(view));
  });

  const dataRoute = (activity, pickSnapshot) => (req, res) => {
    const view = getView(req.params.id);
    if (can(req, activity) && view.published) {
      const data = view.entities
        .map(({ id, alias }) => ({ snapshot: pickSnapshot(view.game, id), alias }))
        .filter(({ snapshot }) => snapshot)
        .map(({ snapshot, alias }) => ({ ...snapshot.data, alias }));
      return res.json({ viewName: view.name, data });
    }
    if (!view.published) throw Problems.notPublished();
    throw Problems.forbidden();
  };
  router.get('/views/:id/data', dataRoute(A.getViewData, (g, id) => store.latestData(g, id)));
  router.get('/views/:id/cached-data', dataRoute(A.getViewCachedData, (g, id) => store.oldestData(g, id)));

  router.post('/views', (req, res) => {
    const request = receive(req, schemas.viewRequest);
    request.entities = request.entities.map(normalize).map(trimAlias);
    ensure(req, A.createViews);
    if (request.featured && !can(req, A.featureView)) throw Problems.cantFeatureView();
    const owner = req.user.name;
    ensureMaxViews(owner, request.game);
    ensureMaxEntities(owner, request.entities);
    ensureEntities(request.entities, request.game);
    ensureRequest(request);
    const isGuild = request.game !== 'LOL' && !!request.extraArguments?.isGuild;
    if (isGuild) {
      ensureGuildViewPublished(request.published);
      ensureGuildNotTracked(request.game, withMode(request.entities[0], request.extraArguments?.mode));
    }

    const viewId = crypto.randomUUID();
    const extraArguments = request.game === 'WOW_CLASSIC'
      ? { type: 'wow_classic', mode: request.extraArguments.mode, isGuild }
      : request.extraArguments ?? null;
    res.json(startOperation(store, {
      type: 'viewToBeCreated',
      data: {
        id: viewId, name: request.name, published: request.published, entities: request.entities, game: request.game,
        owner, featured: request.featured, extraArguments,
      },
      aggregateRoot: `/views/${viewId}`,
      owner,
      resourceId: viewId,
      apply: (op) => {
        store.views.set(viewId, {
          id: viewId,
          name: request.name,
          owner,
          published: request.published,
          featured: request.featured,
          game: request.game,
          entities: resolveViewEntities(request.game, extraArguments?.mode, request.entities, isGuild, op),
          extraArguments,
          guild: isGuild ? withMode(request.entities[0], extraArguments?.mode) : null,
          lastSyncedAt: null,
        });
        return ['viewCreated', { ...viewEventData(getView(viewId)), owner, extraArguments, ...uncheckedOf(op) }];
      },
      sync: () => syncView(viewId),
    }));
  });

  const canEdit = (req, view) =>
    (view.owner === req.user.name && can(req, A.editOwnView)) || can(req, A.editAnyView);

  router.put('/views/:id', (req, res) => {
    const request = receive(req, schemas.viewRequest);
    request.entities = request.entities.map(normalize).map(trimAlias);
    const view = getView(req.params.id);
    if (!canEdit(req, view)) throw Problems.forbidden();
    if (view.featured !== request.featured && !can(req, A.featureView)) throw Problems.cantFeatureView();
    ensureMaxEntities(req.user.name, request.entities);
    ensureEntities(request.entities, request.game);
    ensureSurnames(request.entities);
    if (isGuildView(view)) ensureGuildViewPublished(request.published);

    res.json(startOperation(store, {
      type: 'viewToBeEdited',
      data: {
        id: view.id, name: request.name, published: request.published, entities: request.entities, game: request.game,
        featured: request.featured,
      },
      aggregateRoot: `/views/${view.id}`,
      owner: req.user.name,
      apply: (op) => {
        // extraArguments are not editable: a guild view keeps tracking its guild.
        const entities = resolveViewEntities(request.game, modeOf(view), request.entities, false, op);
        Object.assign(getView(view.id), {
          name: request.name, published: request.published, featured: request.featured, game: request.game, entities,
        });
        return ['viewEdited', { ...viewEventData(getView(view.id)), ...uncheckedOf(op) }];
      },
      sync: () => syncView(view.id),
    }));
  });

  router.patch('/views/:id', (req, res) => {
    const request = receive(req, schemas.viewPatchRequest);
    if (request.entities) request.entities = request.entities.map(normalize).map(trimAlias);
    const view = getView(req.params.id);
    if (!canEdit(req, view)) throw Problems.forbidden();
    if (request.featured != null && !can(req, A.featureView)) throw Problems.cantFeatureView();
    ensureMaxEntities(req.user.name, request.entities);
    ensureEntities(request.entities, request.game);
    ensureSurnames(request.entities);
    if (isGuildView(view)) ensureGuildViewPublished(request.published);

    res.json(startOperation(store, {
      type: 'viewToBePatched',
      data: {
        id: view.id, name: request.name ?? null, published: request.published ?? null, entities: request.entities ?? null,
        game: view.game, featured: request.featured ?? null,
      },
      aggregateRoot: `/views/${view.id}`,
      owner: req.user.name,
      apply: (op) => {
        const current = getView(view.id);
        if (request.entities) current.entities = resolveViewEntities(current.game, modeOf(current), request.entities, false, op);
        if (request.name != null) current.name = request.name;
        if (request.published != null) current.published = request.published;
        if (request.featured != null) current.featured = request.featured;
        return ['viewPatched', {
          id: current.id, name: request.name ?? null, entities: request.entities ? current.entities.map((e) => e.id) : null,
          published: request.published ?? null, game: current.game, featured: request.featured ?? null, ...uncheckedOf(op),
        }];
      },
      sync: () => syncView(view.id),
    }));
  });

  router.delete('/views/:id', (req, res) => {
    const view = getView(req.params.id);
    const allowed = (view.owner === req.user.name && can(req, A.deleteOwnView)) || can(req, A.deleteAnyView);
    if (!allowed) throw Problems.forbidden();
    res.json(startOperation(store, {
      type: 'viewToBeDeleted',
      data: { ...viewEventData(view), owner: view.owner },
      aggregateRoot: `/views/${view.id}`,
      owner: req.user.name,
      // viewDeleted completes the operation; entities stay tracked, like the backend.
      apply: () => {
        store.views.delete(view.id);
        return ['viewDeleted', { ...viewEventData(view), owner: view.owner }];
      },
    }));
  });

  return router;
};
