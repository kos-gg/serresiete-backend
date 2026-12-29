// credentials/: whoever forgot their password gets a link to choose another with the email of their account.
const crypto = require('crypto');
const express = require('express');
const A = require('../activities');
const { requireAccessToken, ensure, logout } = require('../auth');
const { Problems } = require('../problems');
const { receive, required } = require('../schema');
const { startOperation, failIfRequested } = require('../operations');
const { ensureValidPassword } = require('./accounts');

const TIME_BETWEEN_REQUESTS_MS = 15 * 60000;
const LINK_LIFETIME_MS = 60 * 60000;
const hashToken = (token) => crypto.createHash('sha256').update(token).digest('hex');

const passwordResetRequest = { object: { email: required('string') } };
const completionRequest = { object: { token: required('string'), password: required('string') } };

module.exports = (store) => {
  const router = express.Router();
  const jwt = requireAccessToken(store);

  // PasswordResetService.sendLink: no email is sent here, the link is written to the console.
  const sendLink = (id, { userName, email }) => {
    const reset = store.passwordResets.get(userName);
    if (reset?.id !== id) throw new Error(`Password reset ${id} is too old or no longer exists`);
    failIfRequested([email]);
    const token = crypto.randomBytes(32).toString('base64url');
    reset.link = { tokenHash: hashToken(token), expiresAt: new Date(Date.now() + LINK_LIFETIME_MS) };
    store.sentLinks.set(email, token);
    console.log(`Password reset link of ${email}: #token=${token}`);
    return ['passwordResetLinkSent', { passwordResetId: id }];
  };

  router.post('/credentials/password-reset', jwt, (req, res) => {
    const email = receive(req, passwordResetRequest).email.trim().toLowerCase();
    ensure(req, A.requestPasswordReset);
    const user = [...store.users.values()].find((u) => u.email === email && u.password != null);
    const previous = user && store.passwordResets.get(user.userName);
    if (user && !(previous?.requestedAt > new Date(Date.now() - TIME_BETWEEN_REQUESTS_MS))) {
      const id = crypto.randomUUID();
      store.passwordResets.set(user.userName, { id, userName: user.userName, requestedAt: new Date(), link: previous?.link });
      startOperation(store, {
        type: 'passwordResetRequested',
        data: { passwordResetId: id },
        aggregateRoot: `/password-resets/${id}`,
        owner: req.user.name,
        apply: () => sendLink(id, user),
      });
    }
    res.status(202).end();
  });

  router.post('/credentials/password-reset/completion', jwt, (req, res) => {
    const { token, password } = receive(req, completionRequest);
    ensure(req, A.completePasswordReset);
    const tokenHash = hashToken(token);
    const reset = [...store.passwordResets.values()]
      .find((r) => r.link?.tokenHash === tokenHash && r.link.expiresAt > new Date());
    if (!reset) throw Problems.passwordResetLinkNotValid();
    ensureValidPassword(password);
    store.users.get(reset.userName).password = password;
    logout(store, reset.userName);
    store.passwordResets.delete(reset.userName);
    res.status(204).end();
  });

  return router;
};
