// /auth, /credentials, /roles, /activities
const express = require('express');
const A = require('../activities');
const { login, serviceToken, logout, refresh, requireAccessToken, requireRefreshToken, requireBasic, can, ensure } = require('../auth');
const { Problems } = require('../problems');
const { receive, required, optional } = require('../schema');
const { ROLE_NAMES } = require('../games');

const role = { enum: ROLE_NAMES };
const createCredentialRequest = {
  object: { userName: required('string'), password: optional('string'), roles: required({ array: role }) },
};
const editCredentialRequest = { object: { password: optional('string'), roles: required({ array: role }) } };
const patchCredentialRequest = { object: { password: optional('string'), roles: optional({ array: role }) } };
const passwordChangeRequest = { object: { currentPassword: required('string'), newPassword: required('string') } };
const activitiesRequest = { object: { activities: required({ array: 'string' }) } };

// Role path params use Role.fromString ("admin"); anything else throws in the backend (500).
const roleFromPath = (value) => {
  const name = value.toUpperCase();
  if (value !== value.toLowerCase() || !ROLE_NAMES.includes(name)) throw Problems.internal();
  return name;
};

const credentialsWithRoles = (user) => ({ userName: user.userName, roles: [...user.roles] });
const COMMON_PASSWORDS = ['password1', 'password123', 'qwerty123'];
const uniq = (list) => [...new Set(list)];
const isService = (roles) => roles.includes('SERVICE');
const ensurePasswordMatchesRoles = (password, roles) => {
  if (isService(roles) && password != null) throw Problems.serviceAccountWithPassword();
  if (!isService(roles) && password == null) throw Problems.passwordRequired();
};
const ensureValidUserName = (userName) => {
  if (userName.length > 39 || !/^[a-z0-9]+(-[a-z0-9]+)*$/.test(userName)) throw Problems.invalidUserName();
};
const ensureValidPassword = (password) => {
  if (password == null) return;
  const strong = password.length >= 15 || (password.length >= 8 && /[0-9]/.test(password) && /[a-z]/.test(password));
  if (!strong || Buffer.byteLength(password) > 72) throw Problems.invalidPassword();
  if (COMMON_PASSWORDS.includes(password.toLowerCase())) throw Problems.commonPassword();
};
const revokeAccess = (store, userName) => {
  store.passwordResets.delete(userName);
  logout(store, userName);
};

module.exports = (store) => {
  const router = express.Router();
  const jwt = requireAccessToken(store);
  router.param('user', (req, res, next, user) => {
    req.params.user = user.toLowerCase();
    next();
  });

  router.post('/auth', requireBasic(store), (req, res) => res.json(login(store, req.user.name)));
  router.delete('/auth', jwt, (req, res) => {
    ensure(req, A.logout);
    logout(store, req.user.name);
    res.status(200).end();
  });
  router.post('/auth/refresh', requireRefreshToken(store), (req, res) => res.json(refresh(store, req.user.name)));

  router.post('/credentials', jwt, (req, res) => {
    const body = receive(req, createCredentialRequest);
    ensure(req, A.createCredentials);
    const userName = body.userName.toLowerCase();
    ensureValidUserName(userName);
    ensurePasswordMatchesRoles(body.password, body.roles);
    ensureValidPassword(body.password);
    if (store.users.has(userName)) throw Problems.userAlreadyExists();
    store.users.set(userName, { userName, password: body.password, roles: uniq(body.roles) });
    res.status(201).end();
  });
  router.get('/credentials', jwt, (req, res) => {
    ensure(req, A.getAnyCredentials);
    res.json([...store.users.values()].map(credentialsWithRoles));
  });
  router.get('/credentials/:user', jwt, (req, res) => {
    const { user } = req.params;
    const allowed = can(req, A.getAnyCredentialsRoles) || (req.user.name === user && can(req, A.getOwnCredentialsRoles));
    if (!allowed) throw Problems.forbidden();
    const found = store.users.get(user);
    if (!found) throw Problems.notFound(user);
    res.json({ ...credentialsWithRoles(found), email: found.email ?? null });
  });
  router.put('/credentials/:user', jwt, (req, res) => {
    const body = receive(req, editCredentialRequest);
    ensure(req, A.editCredentials);
    ensurePasswordMatchesRoles(body.password, body.roles);
    ensureValidPassword(body.password);
    const user = store.users.get(req.params.user);
    if (user) Object.assign(user, { password: body.password, roles: uniq(body.roles) });
    if (body.password != null) revokeAccess(store, req.params.user);
    res.status(204).end();
  });
  router.patch('/credentials/:user', jwt, (req, res) => {
    const body = receive(req, patchCredentialRequest);
    ensure(req, A.patchCredentials);
    const user = store.users.get(req.params.user);
    const roles = body.roles ?? user?.roles ?? [];
    const password = isService(roles) ? body.password : body.password ?? user?.password;
    ensurePasswordMatchesRoles(password, roles);
    ensureValidPassword(body.password);
    if (user) Object.assign(user, { password, roles: uniq(roles) });
    if (body.password != null) revokeAccess(store, req.params.user);
    res.status(204).end();
  });
  router.post('/credentials/password-change', jwt, (req, res) => {
    const { currentPassword, newPassword } = receive(req, passwordChangeRequest);
    ensure(req, A.changeOwnPassword);
    const user = store.users.get(req.user.name);
    if (user?.password == null || user.password !== currentPassword) throw Problems.wrongPassword();
    ensureValidPassword(newPassword);
    user.password = newPassword;
    revokeAccess(store, user.userName);
    res.status(204).end();
  });
  router.post('/credentials/:user/tokens', jwt, (req, res) => {
    ensure(req, A.createCredentialTokens);
    const user = store.users.get(req.params.user);
    if (!user) throw Problems.notFound(req.params.user);
    if (!isService(user.roles)) throw Problems.notAServiceAccount(user.userName);
    res.status(201).json({ token: serviceToken(store, user.userName) });
  });
  router.delete('/credentials/:user', jwt, (req, res) => {
    ensure(req, A.deleteCredentials);
    if (req.user.name === req.params.user) throw Problems.cantDeleteYourself();
    const deleted = req.params.user;
    store.users.delete(deleted);
    store.passwordResets.delete(deleted);
    logout(store, deleted);
    store.serviceTokens.delete(deleted);
    for (const view of [...store.views.values()]) {
      view.followers = view.followers.filter((f) => f !== deleted);
      if (!view.owners.includes(deleted)) continue;
      view.owners = view.owners.filter((o) => o !== deleted);
      view.invitations = view.invitations.filter((i) => i.createdBy !== deleted);
      if (view.owners.length === 0) store.views.delete(view.id);
    }
    res.status(204).end();
  });

  router.get('/roles', jwt, (req, res) => {
    ensure(req, A.getAnyRoles);
    res.json(ROLE_NAMES);
  });
  router.get('/roles/:role', jwt, (req, res) => {
    const name = roleFromPath(req.params.role);
    ensure(req, A.getAnyRoles);
    // Pair<Role, Set<Activity>>
    res.json({ first: name, second: [...(store.roleActivities[name] ?? [])] });
  });
  router.put('/roles/:role', jwt, (req, res) => {
    const name = roleFromPath(req.params.role);
    const body = receive(req, activitiesRequest);
    ensure(req, A.addActivityToRole);
    store.roleActivities[name] = new Set(body.activities);
    body.activities.forEach((a) => store.activities.add(a));
    res.status(204).end();
  });

  router.get('/activities', jwt, (req, res) => {
    ensure(req, A.getAnyActivities);
    res.json([...store.activities]);
  });

  return router;
};

module.exports.ensureValidUserName = ensureValidUserName;
module.exports.ensureValidPassword = ensureValidPassword;
