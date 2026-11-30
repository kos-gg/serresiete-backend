// /operations, /subscriptions, /skipped-events and /sources/wow/static.
const express = require('express');
const A = require('../activities');
const { requireAccessToken, can, ensure } = require('../auth');
const { Problems } = require('../problems');
const { season } = require('../generators');

module.exports = (store) => {
  const router = express.Router();
  const jwt = requireAccessToken(store);

  // operations/OperationsController.kt: only the caller's own operations, unless they can see any.
  router.get('/operations/:id', jwt, (req, res) => {
    const canSeeAny = can(req, A.getAnyOperationStatus);
    if (!canSeeAny) ensure(req, A.getOperationStatus);
    const op = store.operations.get(req.params.id);
    if (!op || (!canSeeAny && op.owner !== req.user.name)) {
      throw Problems.notFound(req.params.id);
    }
    const json = { id: op.id, status: op.status };
    if (op.status === 'FAILED' && op.error) json.error = op.error;
    if (op.status === 'COMPLETED' && op.uncheckedEntities?.length) json.uncheckedEntities = op.uncheckedEntities;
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

  // Events the subscriptions skipped because they couldn't be deserialized, newest first.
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
