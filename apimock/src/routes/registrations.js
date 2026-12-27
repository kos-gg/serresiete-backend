// registrations/: people without an account request one with their email.
const crypto = require('crypto');
const express = require('express');
const A = require('../activities');
const { requireAccessToken, ensure } = require('../auth');
const { Problems } = require('../problems');
const { receive, required } = require('../schema');

const MAX_REGISTRATIONS = 100;
const EMAIL = /^[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9-]+(\.[a-z0-9-]+)+$/;

const registrationRequest = { object: { email: required('string') } };

module.exports = (store) => {
  const router = express.Router();
  const jwt = requireAccessToken(store);

  router.post('/registrations', jwt, (req, res) => {
    const email = receive(req, registrationRequest).email.trim().toLowerCase();
    ensure(req, A.requestRegistration);
    if (email.length > 254 || !EMAIL.test(email)) throw Problems.invalidEmail();
    if (store.registrations.size >= MAX_REGISTRATIONS) throw Problems.tooManyRegistrations();
    if (![...store.registrations.values()].some((r) => r.email === email)) {
      const id = crypto.randomUUID();
      store.registrations.set(id, { id, email, requestedAt: new Date() });
    }
    res.status(202).end();
  });

  return router;
};
