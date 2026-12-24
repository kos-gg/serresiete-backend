// Tokens and authentication, mirroring auth/AuthService.kt and plugins/Authentication.kt.
const config = require('./config');
const jwt = require('./jwt');
const { Problems } = require('./problems');

const now = () => Math.floor(Date.now() / 1000);

const issueToken = (store, userName, mode, expirationMinutes) => {
  const payload = { username: userName, mode, iss: config.jwtIssuer, iat: now() };
  // Access tokens carry the activities of the user's roles at issue time, so role changes
  // only apply to tokens issued afterwards, like the backend.
  if (mode === 'access') payload.activities = store.activitiesOf(userName);
  if (expirationMinutes != null) payload.exp = now() + expirationMinutes * 60;
  return jwt.sign(payload, config.jwtSecret);
};

const login = (store, userName) => {
  const refreshToken = issueToken(store, userName, 'refresh', config.refreshTokenMinutes);
  store.refreshTokens.set(refreshToken, userName);
  return { accessToken: issueToken(store, userName, 'access', config.accessTokenMinutes), refreshToken };
};

// Only the last service token of each account is valid.
const serviceToken = (store, userName) => {
  const token = issueToken(store, userName, 'access', null);
  store.serviceTokens.set(userName, token);
  return token;
};

const logout = (store, userName) => {
  for (const [token, owner] of store.refreshTokens) if (owner === userName) store.refreshTokens.delete(token);
};

const refresh = (store, userName) => ({
  accessToken: issueToken(store, userName, 'access', config.accessTokenMinutes),
  refreshToken: null,
});

const bearer = (req) => {
  const header = req.get('authorization') ?? '';
  const [scheme, token] = header.split(' ');
  return scheme?.toLowerCase() === 'bearer' && token ? token : null;
};

const validClaims = (token, mode) => {
  const claims = jwt.verify(token, config.jwtSecret);
  if (!claims || typeof claims.username !== 'string' || claims.mode !== mode) return null;
  if (claims.iss !== config.jwtIssuer) return null;
  if (claims.exp !== undefined && claims.exp < now()) return null;
  if (mode === 'access' && !Array.isArray(claims.activities)) return null;
  return claims;
};

// Ktor's default challenge: 401 with an empty body.
const challenge = (res, scheme) =>
  res.status(401).set('WWW-Authenticate', `${scheme} realm="Ktor Server"`).end();

// authenticate("auth-jwt"): sets req.user = { name, activities: Set }.
const requireAccessToken = (store) => (req, res, next) => {
  const token = bearer(req);
  if (!token) return challenge(res, 'Bearer');
  // Fixed dev tokens from the seed, never expire and always have the user's current activities.
  const staticUser = store.staticTokens.get(token);
  if (staticUser && store.users.has(staticUser)) {
    req.user = { name: staticUser, activities: new Set(store.activitiesOf(staticUser)) };
    return next();
  }
  const claims = validClaims(token, 'access');
  if (!claims) return challenge(res, 'Bearer');
  if (claims.exp === undefined && !(store.users.get(claims.username)?.roles.includes('SERVICE')
    && store.serviceTokens.get(claims.username) === token)) {
    return challenge(res, 'Bearer');
  }
  req.user = { name: claims.username, activities: new Set(claims.activities) };
  return next();
};

// authenticate("auth-jwt-refresh")
const requireRefreshToken = (store) => (req, res, next) => {
  const token = bearer(req);
  const claims = token && validClaims(token, 'refresh');
  if (!claims || !store.refreshTokens.has(token)) return challenge(res, 'Bearer');
  req.user = { name: claims.username };
  return next();
};

// authenticate("auth-basic")
const requireBasic = (store) => (req, res, next) => {
  const header = req.get('authorization') ?? '';
  const [scheme, encoded] = header.split(' ');
  if (scheme?.toLowerCase() === 'basic' && encoded) {
    const decoded = Buffer.from(encoded, 'base64').toString('utf8');
    const i = decoded.indexOf(':');
    const user = store.users.get(decoded.slice(0, i));
    if (i > 0 && user?.password != null && user.password === decoded.slice(i + 1)) {
      req.user = { name: user.userName };
      return next();
    }
  }
  return res.status(401).set('WWW-Authenticate', 'Basic realm="Ktor Server", charset=UTF-8').end();
};

const can = (req, activity) => req.user.activities.has(activity);
const ensure = (req, activity) => {
  if (!can(req, activity)) throw Problems.forbidden();
};

module.exports = { login, serviceToken, logout, refresh, requireAccessToken, requireRefreshToken, requireBasic, can, ensure };
