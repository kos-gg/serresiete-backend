// credentials/: whoever forgot their password gets a link to choose another with the email of their account.
const crypto = require('crypto');
const express = require('express');
const A = require('../activities');
const { requireAccessToken, ensure } = require('../auth');
const { receive, required } = require('../schema');
const { startOperation, failIfRequested } = require('../operations');

const TIME_BETWEEN_REQUESTS_MS = 15 * 60000;
const LINK_LIFETIME_MS = 60 * 60000;
const hashToken = (token) => crypto.createHash('sha256').update(token).digest('hex');

const passwordResetRequest = { object: { email: required('string') } };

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

  return router;
};
