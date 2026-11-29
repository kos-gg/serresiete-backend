// /operations, /subscriptions and /sources/wow/static.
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
    if (!op || (!canSeeAny && op.aggregateRoot !== `/credentials/${req.user.name}`)) {
      throw Problems.notFound(req.params.id);
    }
    const json = { id: op.id, status: op.status };
    if (op.status === 'FAILED' && op.error) json.error = op.error;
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

  router.get('/sources/wow/static', jwt, (req, res) => {
    ensure(req, A.getWowStaticData);
    res.json(season);
  });

  return router;
};
