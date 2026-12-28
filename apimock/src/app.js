const express = require('express');
const cors = require('cors');
const { Store } = require('./store');
const { ProblemError, Problems, sendProblem } = require('./problems');

const createApp = (store = new Store()) => {
  const app = express();
  // Like the backend's CORS: any host, credentials allowed.
  app.use(cors({ origin: true, credentials: true }));
  app.use(express.json());

  const api = express.Router();
  api.use(require('./routes/accounts')(store));
  api.use(require('./routes/registrations')(store));
  api.use(require('./routes/passwordReset')(store));
  api.use(require('./routes/views')(store));
  api.use(require('./routes/entities')(store));
  api.use(require('./routes/tasks')(store));
  api.use(require('./routes/system')(store));
  app.use('/api', api);

  // Mock only: back to the seed state.
  app.post('/mock/reset', (req, res) => {
    store.reset();
    res.status(204).end();
  });

  // Unknown routes: Ktor answers 404 with an empty body.
  app.use((req, res) => res.status(404).end());

  // eslint-disable-next-line no-unused-vars
  app.use((err, req, res, next) => {
    if (err instanceof ProblemError) return sendProblem(res, err);
    if (err.type === 'entity.parse.failed') return sendProblem(res, Problems.malformedBody());
    console.error(err);
    return sendProblem(res, Problems.internal());
  });

  app.locals.store = store;
  return app;
};

module.exports = { createApp };
