// registrations/: people without an account request one with their email.
const crypto = require('crypto');
const express = require('express');
const A = require('../activities');
const { requireAccessToken, ensure } = require('../auth');
const { Problems } = require('../problems');
const { receive, required } = require('../schema');

const MAX_REGISTRATIONS = 100;
const EMAIL = /^[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9-]+(\.[a-z0-9-]+)+$/;

const LINK_LIFETIME_MS = 7 * 24 * 60 * 60000;
const hashToken = (token) => crypto.createHash('sha256').update(token).digest('hex');

const registrationRequest = { object: { email: required('string') } };
const reviewRequest = { object: { ids: required({ array: 'string' }) } };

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
      store.registrations.set(id, { id, email, requestedAt: new Date(), link: null });
    }
    res.status(202).end();
  });

  router.get('/registrations', jwt, (req, res) => {
    ensure(req, A.getRegistrations);
    res.json([...store.registrations.values()].map(({ id, email, requestedAt, link }) =>
      ({ id, email, requestedAt, linkExpiresAt: link?.expiresAt ?? null })));
  });
  router.post('/registrations/approvals', jwt, (req, res) => {
    const { ids } = receive(req, reviewRequest);
    ensure(req, A.manageRegistrations);
    const expiresAt = new Date(Date.now() + LINK_LIFETIME_MS);
    res.json([...store.registrations.values()].filter((r) => ids.includes(r.id)).map((registration) => {
      const token = crypto.randomBytes(32).toString('base64url');
      registration.link = { tokenHash: hashToken(token), expiresAt };
      return { id: registration.id, email: registration.email, token, expiresAt };
    }));
  });
  router.post('/registrations/rejections', jwt, (req, res) => {
    const { ids } = receive(req, reviewRequest);
    ensure(req, A.manageRegistrations);
    ids.forEach((id) => store.registrations.delete(id));
    res.status(204).end();
  });

  return router;
};
