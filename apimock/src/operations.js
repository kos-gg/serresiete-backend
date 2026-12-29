// Event-sourced operations (eventsourcing/ + operations/): a mutation answers right away with an
// Operation and is processed later. Here processing runs in two steps, like the backend's
// subscriptions: `apply` at half the delay (e.g. viewCreated: the view exists) and `sync` at the
// full delay (viewSyncCompleted: data synced). Each step returns the [eventType, data] it emits,
// caused by the operation's last event. A throw in either step emits operationFailed with the
// error's message.
const crypto = require('crypto');
const config = require('./config');

const FAIL = 'fail';

// Simulated processing failure for names containing "fail" (README conventions).
const failIfRequested = (names) => {
  const name = names.find((n) => n.toLowerCase().includes(FAIL));
  if (name) throw new Error(`Simulated failure processing "${name}"`);
};

// Serial names of the EventData classes, the "type" of the JSON stored in events.data.
const EVENT_CLASSES = {
  viewToBeCreated: 'ViewToBeCreatedEvent',
  viewToBeEdited: 'ViewToBeEditedEvent',
  viewToBePatched: 'ViewToBePatchedEvent',
  viewCreated: 'ViewCreatedEventEvent',
  viewEdited: 'ViewEditedEventEvent',
  viewPatched: 'ViewPatchedEventEvent',
  viewToBeDeleted: 'ViewToBeDeletedEvent',
  viewDeleted: 'ViewDeletedEvent',
  viewOwnerToBeJoined: 'ViewOwnerToBeJoinedEvent',
  viewOwnerJoined: 'ViewOwnerJoinedEvent',
  viewOwnerToBeLeft: 'ViewOwnerToBeLeftEvent',
  viewOwnerLeft: 'ViewOwnerLeftEvent',
  requestToBeSynced: 'RequestToBeSynced',
  operationFailed: 'OperationFailedEvent',
  viewSyncCompleted: 'ViewSyncCompletedEvent',
  entitySyncCompleted: 'EntitySyncCompletedEvent',
  registrationApproved: 'RegistrationApprovedEvent',
  registrationLinkSent: 'RegistrationLinkSentEvent',
  passwordResetRequested: 'PasswordResetRequestedEvent',
  passwordResetLinkSent: 'PasswordResetLinkSentEvent',
};
const COMPLETION_EVENTS = ['viewSyncCompleted', 'viewDeleted', 'viewOwnerJoined', 'viewOwnerLeft', 'entitySyncCompleted',
  'registrationLinkSent', 'passwordResetLinkSent'];

const enumName = (eventType) => eventType.replace(/[A-Z]/g, (c) => `_${c}`).toUpperCase();

// OperationsService.getOperationStatus
const operationStatus = (op) => {
  if (op.events.some((e) => COMPLETION_EVENTS.includes(e.eventType))) return 'COMPLETED';
  if (op.events.some((e) => e.eventType === 'operationFailed')) return 'FAILED';
  return 'PENDING';
};
const operationError = (op) => op.events.find((e) => e.eventType === 'operationFailed')?.data.error?.message;

const emit = (store, op, eventType, data, causedBy = null) => {
  store.eventVersion += 1;
  const event = { version: store.eventVersion, eventType, causedBy, timestamp: new Date(),
    data: { type: `com.kos.eventsourcing.events.${EVENT_CLASSES[eventType]}`, ...data } };
  op.events.push(event);
  store.eventStored(event.version);
  return event;
};

const failOperation = (store, op, cause, message, stackTrace) => emit(store, op, 'operationFailed', {
  operationId: op.id,
  error: { eventType: enumName(cause.eventType), version: cause.version, payload: cause.data, stackTrace, message },
}, cause.version);

const startOperation = (store, { type, data, aggregateRoot, owner, resourceId, apply, sync }) => {
  const id = crypto.randomUUID();
  const op = { id, aggregateRoot, owner, events: [] };
  store.operations.set(id, op);
  emit(store, op, type, data);

  const run = (step) => {
    if (operationStatus(op) !== 'PENDING') return;
    const cause = op.events[op.events.length - 1];
    try {
      const [eventType, emitted] = step(op);
      emit(store, op, eventType, emitted, cause.version);
    } catch (e) {
      failOperation(store, op, cause, e.message || e.constructor.name, e.stack);
    }
  };

  store.schedule(() => run(apply), config.operationDelayMs / 2);
  if (sync) store.schedule(() => run(sync), config.operationDelayMs);

  // Operation JSON: resourceId only when set (only on view creation).
  const response = { id, type: enumName(type) };
  if (resourceId) response.resourceId = resourceId;
  return response;
};

module.exports = { startOperation, failOperation, failIfRequested, operationStatus, operationError };
