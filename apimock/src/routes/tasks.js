// /tasks, mirroring tasks/TasksRoutes.kt, TasksController.kt and TasksService.kt.
const crypto = require('crypto');
const express = require('express');
const config = require('../config');
const A = require('../activities');
const { requireAccessToken, can, ensure } = require('../auth');
const { Problems } = require('../problems');
const { positiveInt } = require('../query');
const { receive, required, optional } = require('../schema');

// TaskType enum name -> toString() (used by the ?type= query param), in enum order.
const TASK_TYPES = {
  CACHE_WOW_DATA_TASK: 'cacheWowDataTask',
  CACHE_WOW_CLASSIC_DATA_TASK: 'cacheWowClassicDataTask',
  CACHE_WOW_FOREVER_DATA_TASK: 'cacheWowForeverDataTask',
  CACHE_LOL_DATA_TASK: 'cacheLolDataTask',
  TOKEN_CLEANUP_TASK: 'tokenCleanupTask',
  TASK_CLEANUP_TASK: 'taskCleanupTask',
  UPDATE_LOL_ENTITIES_TASK: 'updateLolEntitiesTask',
  CACHE_CLEAR_TASK: 'cacheClearTask',
  UPDATE_WOW_CLASSIC_GUILDS: 'updateWowClassicGuilds',
  UPDATE_MYTHIC_PLUS_SEASON: 'updateMythicPlusSeason',
  CACHE_GAME_VIEW_DATA_TASK: 'cacheGameViewDataTask',
  UPDATE_WOW_GUILDS: 'updateWowGuilds',
  UPDATE_WOW_FOREVER_GUILDS: 'updateWowForeverGuilds',
  EVENT_CLEANUP_TASK: 'eventCleanupTask',
};
const TASK_STATUSES = ['pending', 'successful', 'error', 'warning'];
const CACHE_TASK_GAME = {
  CACHE_WOW_DATA_TASK: 'WOW',
  CACHE_WOW_CLASSIC_DATA_TASK: 'WOW_CLASSIC',
  CACHE_WOW_FOREVER_DATA_TASK: 'WOW_FOREVER',
  CACHE_LOL_DATA_TASK: 'LOL',
};

const taskRequest = {
  object: { type: required({ enum: Object.keys(TASK_TYPES) }), arguments: optional({ map: 'string' }) },
};

// Task JSON: retryAfter is omitted when null, and `error` ({ arguments, detail }) is only shown to callers
// with `get task errors`.
const taskJson = (t, withErrors) => {
  const taskStatus = { status: t.status };
  if (t.retryAfter) taskStatus.retryAfter = t.retryAfter.toISOString();
  const json = { id: t.id, type: t.type, taskStatus, inserted: t.inserted.toISOString() };
  if (withErrors && t.error) json.error = t.error;
  return json;
};

module.exports = (store) => {
  const router = express.Router();
  router.use('/tasks', requireAccessToken(store));

  // What the runner does. Returns { retryAfter? } or throws an Error with the failure detail (`warning` for WARNING).
  const runTask = (type, args) => {
    const game = CACHE_TASK_GAME[type];
    if (game) {
      const now = new Date();
      store.entities[game].forEach((entity) => store.syncEntity(game, entity, now));
      return {};
    }
    if (type === 'CACHE_GAME_VIEW_DATA_TASK') {
      const viewId = args?.viewId;
      if (!viewId) throw new Error('viewId argument is required');
      const view = store.views.get(viewId);
      if (!view) throw new Error(`view ${viewId} not found`);
      if (args.client && !view.owners.includes(args.client)) throw new Error(`${args.client} does not own view ${viewId}`);
      const cooldownMs = config.viewSyncCooldownSeconds * 1000;
      if (view.lastSyncedAt && Date.now() <= view.lastSyncedAt.getTime() + cooldownMs) {
        const error = new Error(`view ${view.id} was synced recently`);
        error.retryAfter = new Date(view.lastSyncedAt.getTime() + cooldownMs);
        error.warning = true;
        throw error;
      }
      const now = new Date();
      view.entities.forEach(({ id }) => {
        const entity = store.entities[view.game].get(id);
        if (entity) store.syncEntity(view.game, entity, now);
      });
      view.lastSyncedAt = now;
      return { retryAfter: new Date(now.getTime() + cooldownMs) };
    }
    return {}; // Other tasks have no visible effect in the mock.
  };

  const canRun = (req, type) =>
    can(req, A.runTask) || (type === 'CACHE_GAME_VIEW_DATA_TASK' && can(req, A.runViewSyncTask));

  router.post('/tasks', (req, res) => {
    const body = receive(req, taskRequest);
    if (!canRun(req, body.type)) throw Problems.forbidden();
    const args = can(req, A.runTask) ? body.arguments : { ...body.arguments, client: req.user.name };
    const id = crypto.randomUUID();
    const task = { id, type: body.type, status: 'PENDING', inserted: new Date() };
    store.tasks.set(id, task);
    store.schedule(() => {
      try {
        const { retryAfter } = runTask(body.type, args);
        Object.assign(task, { status: 'SUCCESSFUL', retryAfter, inserted: new Date() });
      } catch (e) {
        const error = { arguments: args ?? null, detail: e.message };
        Object.assign(task, { status: e.warning ? 'WARNING' : 'ERROR', retryAfter: e.retryAfter, inserted: new Date(), error });
      }
    }, config.taskDelayMs);
    res.status(201).set('Location', `/tasks/${id}`).json({ id });
  });

  router.get('/tasks', (req, res) => {
    const q = req.query;
    let type = null;
    if (q.type !== undefined) {
      type = Object.keys(TASK_TYPES).find((k) => TASK_TYPES[k] === q.type);
      if (!type) throw Problems.invalidQueryParameter('type', q.type, Object.values(TASK_TYPES));
    }
    let statuses = null;
    if (q.status !== undefined) {
      statuses = q.status.split(',');
      if (!statuses.every((s) => TASK_STATUSES.includes(s))) {
        throw Problems.invalidQueryParameter('status', q.status, TASK_STATUSES);
      }
      statuses = statuses.map((s) => s.toUpperCase());
    }
    const page = positiveInt('page', q.page);
    const limit = positiveInt('limit', q.limit);
    ensure(req, A.getTasks);
    const withErrors = can(req, A.getTaskErrors);
    const all = [...store.tasks.values()]
      .filter((t) => (!type || t.type === type) && (!statuses || statuses.includes(t.status)))
      .sort((a, b) => b.inserted - a.inserted || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0));
    const records = limit ? all.slice(((page ?? 1) - 1) * limit, (page ?? 1) * limit) : all;
    const body = { records: records.map((t) => taskJson(t, withErrors)) };
    if (q.include === 'metadata') return res.json({ metadata: { totalCount: all.length }, ...body });
    return res.json(body);
  });

  router.get('/tasks/:id', (req, res) => {
    const task = store.tasks.get(req.params.id);
    if (!task) throw Problems.notFound(req.params.id);
    ensure(req, A.getTask);
    res.json(taskJson(task, can(req, A.getTaskErrors)));
  });

  return router;
};
