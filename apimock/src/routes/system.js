// /operations, /operations/{id}/events, /subscriptions, /skipped-events and /sources/wow/static.
const express = require('express');
const A = require('../activities');
const { requireAccessToken, can, ensure } = require('../auth');
const { Problems } = require('../problems');
const { season } = require('../generators');
const { operationStatus, operationError } = require('../operations');
const { toEntityResponse } = require('../games');
const { positiveInt } = require('../query');

const operationJson = (op) => ({
  id: op.id,
  owner: op.owner,
  aggregateRoot: op.aggregateRoot,
  type: op.events[0].eventType,
  status: operationStatus(op),
  startedAt: op.events[0].timestamp.toISOString(),
  lastEventAt: op.events[op.events.length - 1].timestamp.toISOString(),
  eventCount: op.events.length,
});

module.exports = (store) => {
  const router = express.Router();
  const jwt = requireAccessToken(store);

  router.get('/operations', jwt, (req, res) => {
    const q = req.query;
    const page = positiveInt('page', q.page);
    const limit = positiveInt('limit', q.limit);
    ensure(req, A.getOperations);
    const all = [...store.operations.values()]
      .filter((op) => (q.owner === undefined || op.owner === q.owner)
        && (q.aggregateRoot === undefined || op.aggregateRoot.startsWith(q.aggregateRoot))
        && (q.operationId === undefined || op.id === q.operationId))
      .sort((a, b) => b.events[0].version - a.events[0].version);
    const records = limit ? all.slice(((page ?? 1) - 1) * limit, (page ?? 1) * limit) : all;
    const body = { records: records.map(operationJson) };
    if (q.include === 'metadata') return res.json({ metadata: { totalCount: all.length }, ...body });
    return res.json(body);
  });

  router.get('/operations/:id/events', jwt, (req, res) => {
    ensure(req, A.getOperations);
    const op = store.operations.get(req.params.id);
    if (!op) throw Problems.notFound(req.params.id);
    res.json(op.events.map((e) => ({
      version: e.version, eventType: e.eventType, causedBy: e.causedBy, timestamp: e.timestamp.toISOString(), data: e.data,
    })));
  });

  // operations/OperationsController.kt: only the caller's own operations, unless they can see any.
  router.get('/operations/:id', jwt, (req, res) => {
    const canSeeAny = can(req, A.getAnyOperationStatus);
    if (!canSeeAny) ensure(req, A.getOperationStatus);
    const op = store.operations.get(req.params.id);
    if (!op || (!canSeeAny && op.owner !== req.user.name)) {
      throw Problems.notFound(req.params.id);
    }
    const status = operationStatus(op);
    const json = { id: op.id, status };
    if (status === 'FAILED' && operationError(op)) json.error = operationError(op);
    if (status === 'COMPLETED' && op.unchecked?.length) json.uncheckedEntities = op.unchecked.map(toEntityResponse);
    res.json(json);
  });

  router.get('/subscriptions', jwt, (req, res) => {
    ensure(req, A.getEventSubscriptions);
    res.json(Object.fromEntries(Object.entries(store.subscriptions).map(([name, s]) => {
      const state = { status: s.status, version: s.version, time: s.time.toISOString() };
      if (s.lastError) state.lastError = s.lastError;
      return [name, state];
    })));
  });

  router.get('/skipped-events', jwt, (req, res) => {
    ensure(req, A.getSkippedEvents);
    res.json([...store.skippedEvents].sort((a, b) => b.version - a.version).map((e) => ({
      version: e.version,
      operationId: e.operationId,
      aggregateRoot: e.aggregateRoot,
      owner: e.owner,
      eventType: e.eventType,
      data: e.data,
      reason: e.reason,
      skippedAt: e.skippedAt.toISOString(),
    })));
  });

  router.get('/sources/wow/static', jwt, (req, res) => {
    ensure(req, A.getWowStaticData);
    res.json(season);
  });

  return router;
};
