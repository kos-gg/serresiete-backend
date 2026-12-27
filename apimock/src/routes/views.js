// /views, mirroring views/ViewsRoutes.kt, ViewsController.kt and ViewsService.kt.
const crypto = require('crypto');
const express = require('express');
const A = require('../activities');
const { requireAccessToken, can, ensure } = require('../auth');
const { Problems } = require('../problems');
const { receive } = require('../schema');
const { startOperation, failIfRequested } = require('../operations');
const { guildRoster, groupJson } = require('../generators');
const {
  GAMES, GAME_NAMES, gameFromParam, ROLE_LIMITS, schemas, normalize, withMode, belongsTo, hasValidRegion,
  missesSurname, hasSurname, entityJson, isWowClassicMode,
} = require('../games');
const { positiveInt } = require('../query');

const VIEW_ID_ALPHABET = 'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789';
const newViewId = () =>
  Array.from({ length: 8 }, () => VIEW_ID_ALPHABET[crypto.randomInt(VIEW_ID_ALPHABET.length)]).join('');

// SimpleView JSON (field order and omitted nulls as the backend).
const simpleViewJson = (v) => {
  const json = {
    id: v.id,
    name: v.name,
    owners: v.owners,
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
    const { id, name, owners, published, game, featured, ...rest } = simple;
    return { id, name, owners, published, entities, game, featured, ...rest };
  };

  // --- Limits and validations (ViewsService) --------------------------------------------------

  const maxFor = (owner, key) => {
    const roles = store.users.get(owner)?.roles ?? [];
    if (roles.length === 0) throw Problems.userWithoutRoles();
    return Math.max(...roles.map((r) => ROLE_LIMITS[r][key]));
  };
  const ensureMaxViews = (owner, game) => {
    const own = [...store.views.values()].filter((v) => v.owners.includes(owner) && v.game === game).length;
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
  const isGuildView = (view) => view.game !== 'LOL' && !!view.extraArguments?.isGuild;
  const isOwner = (req, view) => view.owners.includes(req.user.name);
  // ViewsEventService.existingView: joining or leaving a view deleted meanwhile fails the operation.
  const existingView = (id) => {
    const view = store.views.get(id);
    if (!view) throw new Error(`View ${id} no longer exists`);
    return view;
  };

  const ensureUserExists = (userName) => {
    if (!store.users.has(userName)) throw new Error(`User ${userName} no longer exists`);
  };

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
  // ViewToBeDeletedEvent / ViewDeletedEvent: the view's owners when it was deleted.
  const deletedViewData = (v) => ({ id: v.id, name: v.name, owners: v.owners, ...viewEventData(v) });

  // ViewOwnerToBeJoinedEvent: who invited the user is left out when they joined a guild view.
  const joinView = (viewId, owner, invitedBy) => {
    const data = invitedBy ? { id: viewId, owner, invitedBy } : { id: viewId, owner };
    return startOperation(store, {
      type: 'viewOwnerToBeJoined',
      data,
      aggregateRoot: `/views/${viewId}`,
      owner,
      resourceId: viewId,
      apply: () => {
        const view = existingView(viewId);
        ensureUserExists(owner);
        if (!view.owners.includes(owner)) view.owners = [...view.owners, owner];
        view.followers = view.followers.filter((f) => f !== owner);
        return ['viewOwnerJoined', data];
      },
    });
  };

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

    const followed = typeof q.followed === 'string' && q.followed.toLowerCase() === 'true';
    let visible = () => true;
    if (followed) {
      ensure(req, A.followViews);
      visible = (v) => v.published && v.followers.includes(req.user.name);
    } else if (!can(req, A.getAnyViews)) {
      ensure(req, A.getOwnViews);
      visible = (v) => isOwner(req, v);
    }
    const all = [...store.views.values()].filter(
      (v) => (!featured || v.featured) && (!game || v.game === game) && visible(v)
    );
    const records = limit ? all.slice(((page ?? 1) - 1) * limit, (page ?? 1) * limit) : all;
    const body = { records: records.map(simpleViewJson) };
    if (includeMetadata) return res.json({ metadata: { totalCount: all.length }, ...body });
    return res.json(body);
  });

  router.get('/views/:id', (req, res) => {
    const view = getView(req.params.id);
    if (!((isOwner(req, view) && can(req, A.getOwnView)) || can(req, A.getAnyView))) throw Problems.forbidden();
    res.json(viewJson(view));
  });

  // The guild a view tracks as the backend stores it, in lowercase, or null.
  const groupOf = ({ game, guild }) => guild && groupJson(game, {
    name: guild.name.toLowerCase(), region: guild.region.toLowerCase(), realm: guild.realm?.toLowerCase(), mode: guild.mode,
  });

  const dataRoute = (activity, pickSnapshot) => (req, res) => {
    const view = getView(req.params.id);
    if (can(req, activity) && view.published) {
      const data = view.entities
        .map(({ id, alias }) => ({ snapshot: pickSnapshot(view.game, id), alias }))
        .filter(({ snapshot }) => snapshot)
        .map(({ snapshot, alias }) => ({ ...snapshot.data, alias }));
      return res.json({ viewName: view.name, group: groupOf(view), data });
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
    ensureMaxEntities(owner, request.entities);
    ensureEntities(request.entities, request.game);
    ensureRequest(request);
    const isGuild = request.game !== 'LOL' && !!request.extraArguments?.isGuild;
    if (isGuild) ensureGuildViewPublished(request.published);
    const trackingView = isGuild
      ? store.views.get(store.guildViewId(request.game, withMode(request.entities[0], request.extraArguments?.mode)))
      : null;
    if (trackingView?.owners.includes(owner)) throw Problems.alreadyViewOwner(trackingView.id);
    ensureMaxViews(owner, request.game);

    // Joining a guild's view: the user becomes one more of its owners.
    if (trackingView) return res.json(joinView(trackingView.id, owner));

    const viewId = newViewId();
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
        ensureUserExists(owner);
        store.views.set(viewId, {
          id: viewId,
          name: request.name,
          owners: [owner],
          followers: [],
          invitations: [],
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
    (isOwner(req, view) && can(req, A.editOwnView)) || can(req, A.editAnyView);

  router.put('/views/:id', (req, res) => {
    const request = receive(req, schemas.viewRequest);
    request.entities = request.entities.map(normalize).map(trimAlias);
    const view = getView(req.params.id);
    if (!canEdit(req, view)) throw Problems.forbidden();
    // A guild view's roster comes from the guild and its name is the one it was created with: no PUT, even for admins.
    if (isGuildView(view)) throw Problems.guildViewNotEditable();
    if (view.featured !== request.featured && !can(req, A.featureView)) throw Problems.cantFeatureView();
    ensureMaxEntities(req.user.name, request.entities);
    ensureEntities(request.entities, request.game);
    ensureSurnames(request.entities);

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
    if (isGuildView(view) && (request.name != null || request.entities != null)) throw Problems.guildViewNotEditable();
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
    const allowed = (isOwner(req, view) && can(req, A.deleteOwnView)) || can(req, A.deleteAnyView);
    if (!allowed) throw Problems.forbidden();
    const owner = req.user.name;
    // An owner deleting a view leaves it; the view is deleted when its last owner leaves.
    if (isOwner(req, view)) {
      return res.json(startOperation(store, {
        type: 'viewOwnerToBeLeft',
        data: { id: view.id, owner },
        aggregateRoot: `/views/${view.id}`,
        owner,
        apply: () => {
          const current = existingView(view.id);
          const remainingOwners = current.owners.filter((o) => o !== owner);
          if (remainingOwners.length > 0) {
            current.owners = remainingOwners;
            current.invitations = current.invitations.filter((i) => i.createdBy !== owner);
            return ['viewOwnerLeft', { id: current.id, owner }];
          }
          store.views.delete(current.id);
          return ['viewDeleted', deletedViewData(current)];
        },
      }));
    }
    res.json(startOperation(store, {
      type: 'viewToBeDeleted',
      data: deletedViewData(view),
      aggregateRoot: `/views/${view.id}`,
      owner,
      // viewDeleted completes the operation; entities stay tracked, like the backend.
      apply: () => {
        store.views.delete(view.id);
        return ['viewDeleted', deletedViewData(view)];
      },
    }));
  });

  // --- Invitations (ViewsService.invite / acceptInvitation) ----------------------------------------

  const INVITATION_MS = 60 * 60 * 1000;
  const hashToken = (token) => crypto.createHash('sha256').update(token).digest('hex');
  const usableInvitation = (view, hash) =>
    view?.invitations.find((i) => i.hash === hash && i.expiresAt > new Date());

  router.post('/views/:id/invitations', (req, res) => {
    ensure(req, A.editOwnView);
    const view = getView(req.params.id);
    if (!isOwner(req, view)) throw Problems.forbidden();
    if (isGuildView(view)) throw Problems.guildViewNotInvitable();
    if (!view.published) throw Problems.notPublished();
    const now = new Date();
    const token = crypto.randomBytes(32).toString('base64url');
    const expiresAt = new Date(now.getTime() + INVITATION_MS);
    view.invitations = [
      ...view.invitations.filter((i) => i.expiresAt > now),
      { hash: hashToken(token), createdBy: req.user.name, expiresAt },
    ];
    res.json({ token, expiresAt: expiresAt.toISOString() });
  });

  // The invitation is used only once the other checks pass, so a rejected attempt doesn't waste it.
  router.post('/views/:id/invitations/accept', (req, res) => {
    const { token } = receive(req, schemas.acceptInvitationRequest);
    ensure(req, A.createViews);
    const guest = req.user.name;
    const view = store.views.get(req.params.id);
    const invitation = usableInvitation(view, hashToken(token));
    if (!invitation) throw Problems.invitationNotValid();
    if (isOwner(req, view)) throw Problems.alreadyViewOwner(view.id);
    ensureMaxViews(guest, view.game);
    view.invitations = view.invitations.filter((i) => i !== invitation);
    res.json(joinView(view.id, guest, invitation.createdBy));
  });

  // Unlike the other writes these aren't operations: they are done when they answer.
  router.put('/views/:id/follow', (req, res) => {
    ensure(req, A.followViews);
    const follower = req.user.name;
    const view = getView(req.params.id);
    if (isGuildView(view)) throw Problems.guildViewNotFollowable();
    if (!view.published) throw Problems.notPublished();
    if (isOwner(req, view)) throw Problems.alreadyViewOwner(view.id);
    if (!view.followers.includes(follower)) {
      const followed = [...store.views.values()]
        .filter((v) => v.published && v.game === view.game && v.followers.includes(follower)).length;
      if (followed >= maxFor(follower, 'maxFollowedViews')) throw Problems.tooManyFollowedViews();
      view.followers = [...view.followers, follower];
    }
    res.status(204).end();
  });

  router.delete('/views/:id/follow', (req, res) => {
    ensure(req, A.followViews);
    const view = store.views.get(req.params.id);
    if (!view?.followers.includes(req.user.name)) throw Problems.viewNotFollowed(req.params.id);
    view.followers = view.followers.filter((f) => f !== req.user.name);
    res.status(204).end();
  });

  return router;
};
