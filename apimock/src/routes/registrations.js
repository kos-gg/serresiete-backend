// registrations/: people without an account request one with their email.
const crypto = require('crypto');
const express = require('express');
const A = require('../activities');
const { requireAccessToken, ensure } = require('../auth');
const { Problems } = require('../problems');
const { receive, required } = require('../schema');
const { startOperation, failIfRequested } = require('../operations');
const { ensureValidUserName, ensureValidPassword } = require('./accounts');

const MAX_REGISTRATIONS = 100;
const EMAIL = /^[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9-]+(\.[a-z0-9-]+)+$/;

const LINK_LIFETIME_MS = 7 * 24 * 60 * 60000;
const hashToken = (token) => crypto.createHash('sha256').update(token).digest('hex');

const registrationRequest = { object: { email: required('string') } };
const completionRequest = {
  object: { token: required('string'), userName: required('string'), password: required('string') },
};
const reviewRequest = { object: { ids: required({ array: 'string' }) } };

module.exports = (store) => {
  const router = express.Router();
  const jwt = requireAccessToken(store);

  // RegistrationsService.sendLink: no email is sent here, the link is written to the console.
  const sendLink = (id) => {
    const registration = store.registrations.get(id);
    if (!registration) throw new Error(`Registration ${id} no longer exists`);
    failIfRequested([registration.email]);
    const token = crypto.randomBytes(32).toString('base64url');
    registration.link = { tokenHash: hashToken(token), expiresAt: new Date(Date.now() + LINK_LIFETIME_MS) };
    store.sentLinks.set(registration.email, token);
    console.log(`Registration link of ${registration.email}: /signup/complete#token=${token}`);
    return ['registrationLinkSent', { registrationId: id }];
  };

  router.post('/registrations', jwt, (req, res) => {
    const email = receive(req, registrationRequest).email.trim().toLowerCase();
    ensure(req, A.requestRegistration);
    if (email.length > 254 || !EMAIL.test(email)) throw Problems.invalidEmail();
    if (store.registrations.size >= MAX_REGISTRATIONS) throw Problems.tooManyRegistrations();
    const known = [...store.registrations.values(), ...store.users.values()].some((r) => r.email === email);
    if (!known) {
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
  router.post('/registrations/completion', jwt, (req, res) => {
    const body = receive(req, completionRequest);
    ensure(req, A.completeRegistration);
    const tokenHash = hashToken(body.token);
    const registration = [...store.registrations.values()]
      .find((r) => r.link?.tokenHash === tokenHash && r.link.expiresAt > new Date());
    if (!registration) throw Problems.registrationLinkNotValid();
    const userName = body.userName.toLowerCase();
    ensureValidUserName(userName);
    ensureValidPassword(body.password);
    if ([...store.users.values()].some((u) => u.email === registration.email)) throw Problems.emailAlreadyRegistered();
    if (store.users.has(userName)) throw Problems.userAlreadyExists();
    store.users.set(userName, { userName, password: body.password, roles: ['USER'], email: registration.email });
    store.registrations.delete(registration.id);
    res.status(201).end();
  });
  router.post('/registrations/approvals', jwt, (req, res) => {
    const { ids } = receive(req, reviewRequest);
    ensure(req, A.manageRegistrations);
    const approved = [...store.registrations.values()].filter((r) => ids.includes(r.id));
    res.status(202).json(approved.map(({ id }) => startOperation(store, {
      type: 'registrationApproved',
      data: { registrationId: id },
      aggregateRoot: `/registrations/${id}`,
      owner: req.user.name,
      apply: () => sendLink(id),
    })));
  });
  router.post('/registrations/rejections', jwt, (req, res) => {
    const { ids } = receive(req, reviewRequest);
    ensure(req, A.manageRegistrations);
    ids.forEach((id) => store.registrations.delete(id));
    res.status(204).end();
  });

  return router;
};
