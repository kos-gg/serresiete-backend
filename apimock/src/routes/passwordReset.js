// credentials/: whoever forgot their password gets a link to choose another with the email of their account.
const crypto = require('crypto');
const express = require('express');
const A = require('../activities');
const { requireAccessToken, ensure } = require('../auth');
const { receive, required } = require('../schema');

const TIME_BETWEEN_REQUESTS_MS = 15 * 60000;

const passwordResetRequest = { object: { email: required('string') } };

module.exports = (store) => {
  const router = express.Router();
  const jwt = requireAccessToken(store);

  router.post('/credentials/password-reset', jwt, (req, res) => {
    const email = receive(req, passwordResetRequest).email.trim().toLowerCase();
    ensure(req, A.requestPasswordReset);
    const user = [...store.users.values()].find((u) => u.email === email && u.password != null);
    const previous = user && store.passwordResets.get(user.userName);
    if (user && !(previous?.requestedAt > new Date(Date.now() - TIME_BETWEEN_REQUESTS_MS))) {
      const id = crypto.randomUUID();
      store.passwordResets.set(user.userName, { id, userName: user.userName, requestedAt: new Date(), link: previous?.link });
    }
    res.status(202).end();
  });

  return router;
};
