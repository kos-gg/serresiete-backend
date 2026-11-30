// Event-sourced operations (eventsourcing/ + operations/): a mutation answers right away with an
// Operation and is processed later. Here processing runs in two steps, like the backend's
// subscriptions: `apply` at half the delay (e.g. VIEW_CREATED: the view exists) and `sync` at the
// full delay (VIEW_SYNC_COMPLETED: data synced, operation COMPLETED). A throw in either step
// fails the operation with the error's message.
const crypto = require('crypto');
const config = require('./config');

const FAIL = 'fail';

// Simulated processing failure for names containing "fail" (README conventions).
const failIfRequested = (names) => {
  const name = names.find((n) => n.toLowerCase().includes(FAIL));
  if (name) throw new Error(`Simulated failure processing "${name}"`);
};

const startOperation = (store, { type, aggregateRoot, owner, resourceId, apply, sync, subscription = 'views', syncSubscription }) => {
  const id = crypto.randomUUID();
  const op = { id, type, aggregateRoot, owner, status: 'PENDING', error: null };
  store.operations.set(id, op);

  const run = (step, sub) => {
    if (op.status !== 'PENDING') return false;
    try {
      step?.(op);
      store.processed(sub);
      return true;
    } catch (e) {
      op.status = 'FAILED';
      op.error = e.message || e.constructor.name;
      store.processed(sub, op.error);
      return false;
    }
  };

  store.schedule(() => run(apply, subscription), config.operationDelayMs / 2);
  store.schedule(() => {
    if (run(sync, syncSubscription ?? subscription)) op.status = 'COMPLETED';
  }, config.operationDelayMs);

  // Operation JSON: resourceId only when set (only on view creation).
  const response = { id, type };
  if (resourceId) response.resourceId = resourceId;
  return response;
};

module.exports = { startOperation, failIfRequested };
