// Contract tests: the mock must answer like the backend (status codes, problem codes, JSON shapes).
process.env.MOCK_OPERATION_DELAY_MS = '60';
process.env.MOCK_TASK_DELAY_MS = '40';

const { test, before, after, beforeEach } = require('node:test');
const assert = require('node:assert/strict');
const { createApp } = require('../src/app');
const config = require('../src/config');
const jwt = require('../src/jwt');

let server;
let base;
const store = { app: null };

before(async () => {
  store.app = createApp();
  server = store.app.listen(0);
  await new Promise((resolve) => server.once('listening', resolve));
  base = `http://localhost:${server.address().port}`;
});
after(() => server.close());
beforeEach(() => store.app.locals.store.reset());

const call = async (method, path, { token, body, basic, contentType = 'application/json' } = {}) => {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (basic) headers.Authorization = `Basic ${Buffer.from(basic).toString('base64')}`;
  if (body !== undefined) headers['Content-Type'] = contentType;
  const res = await fetch(`${base}/api${path}`, {
    method, headers, body: body === undefined ? undefined : typeof body === 'string' ? body : JSON.stringify(body),
  });
  const text = await res.text();
  return { status: res.status, headers: res.headers, body: text ? JSON.parse(text) : undefined };
};
const login = async (user) => user === 'service'
  ? (await call('POST', '/credentials/service/tokens', { token: 'mock-access-token' })).body.token
  : (await call('POST', '/auth', { basic: `${user}:1234` })).body.accessToken;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const settle = async (token, opId) => {
  for (let i = 0; i < 50; i++) {
    const { body } = await call('GET', `/operations/${opId}`, { token });
    if (body.status !== 'PENDING') return body;
    await sleep(20);
  }
  throw new Error('operation never settled');
};
const problem = (res, status, code) => {
  assert.equal(res.status, status, JSON.stringify(res.body));
  assert.equal(res.body.code, code);
  assert.equal(res.headers.get('content-type').split(';')[0], 'application/problem+json');
};

const wowView = (overrides = {}) => ({
  name: 'New view', published: true, featured: false, game: 'WOW',
  entities: [{ type: 'wow', name: 'Thrall', region: 'eu', realm: 'zuljin' }],
  ...overrides,
});

// --- Auth ------------------------------------------------------------------------------------

test('login returns access and refresh tokens', async () => {
  const user = await call('POST', '/auth', { basic: 'eric:1234' });
  assert.equal(user.status, 200);
  assert.match(user.body.accessToken, /^[\w-]+\.[\w-]+\.[\w-]+$/);
  assert.match(user.body.refreshToken, /^[\w-]+\.[\w-]+\.[\w-]+$/);
});

test('users without a password can never log in', async () => {
  for (const basic of ['service:1234', 'service:', 'service:undefined', 'service:null']) {
    assert.equal((await call('POST', '/auth', { basic })).status, 401);
  }
});

test('wrong credentials answer 401 with a Basic challenge and no body', async () => {
  const res = await call('POST', '/auth', { basic: 'eric:nope' });
  assert.equal(res.status, 401);
  assert.equal(res.body, undefined);
  assert.match(res.headers.get('www-authenticate'), /^Basic/);
});

test('refresh needs a refresh token and returns a new access token', async () => {
  const { refreshToken, accessToken } = (await call('POST', '/auth', { basic: 'eric:1234' })).body;
  assert.equal((await call('POST', '/auth/refresh', { token: accessToken })).status, 401);
  const res = await call('POST', '/auth/refresh', { token: refreshToken });
  assert.equal(res.status, 200);
  assert.equal(res.body.refreshToken, null);
  assert.equal((await call('GET', '/views', { token: res.body.accessToken })).status, 200);
});

test('requests without a valid access token get 401', async () => {
  assert.equal((await call('GET', '/views')).status, 401);
  assert.equal((await call('GET', '/views', { token: 'garbage' })).status, 401);
});

test('static dev tokens from the seed work', async () => {
  assert.equal((await call('GET', '/credentials', { token: 'mock-access-token' })).status, 200);
  assert.equal((await call('GET', '/sources/wow/static', { token: 'mock-service-token' })).status, 200);
});

test('logout revokes the refresh tokens of the user', async () => {
  const { accessToken, refreshToken } = (await call('POST', '/auth', { basic: 'eric:1234' })).body;
  assert.equal((await call('DELETE', '/auth', { token: accessToken })).status, 200);
  assert.equal((await call('POST', '/auth/refresh', { token: refreshToken })).status, 401);
});

test('a non-expiring access token is rejected unless it was issued to a service account', async () => {
  const unexpiring = (username) =>
    jwt.sign({ username, mode: 'access', iss: config.jwtIssuer, activities: ['get any activities'] }, config.jwtSecret);
  assert.equal((await call('GET', '/activities', { token: unexpiring('eric') })).status, 401);
  assert.equal((await call('GET', '/activities', { token: unexpiring('service') })).status, 401);
});

test('a new service token revokes the previous one', async () => {
  const previous = await login('service');
  assert.equal((await call('GET', '/sources/wow/static', { token: previous })).status, 200);
  await new Promise((resolve) => setTimeout(resolve, 1000));
  const last = await login('service');
  assert.equal((await call('GET', '/sources/wow/static', { token: previous })).status, 401);
  assert.equal((await call('GET', '/sources/wow/static', { token: last })).status, 200);
});

test('logout answers 200 with no body', async () => {
  const res = await call('DELETE', '/auth', { token: await login('eric') });
  assert.equal(res.status, 200);
  assert.equal(res.body, undefined);
});

// --- Views -----------------------------------------------------------------------------------

test('admins list every view, users only their own', async () => {
  const all = await call('GET', '/views', { token: await login('weewee') });
  const own = await call('GET', '/views', { token: await login('eric') });
  assert.ok(all.body.records.length > own.body.records.length);
  assert.ok(own.body.records.every((v) => v.owners.includes('eric')));
  assert.equal('metadata' in all.body, false);
});

test('views support game filter, featured, pagination and metadata', async () => {
  const token = await login('weewee');
  const page = await call('GET', '/views?page=2&limit=2&include=metadata', { token });
  assert.equal(page.body.records.length, 2);
  assert.equal(page.body.metadata.totalCount, 9);
  const lol = await call('GET', '/views?game=lol', { token });
  assert.ok(lol.body.records.every((v) => v.game === 'LOL'));
  const featured = await call('GET', '/views?featured=true', { token });
  assert.ok(featured.body.records.every((v) => v.featured));
});

test('invalid query params answer INVALID_QUERY_PARAMETER with the allowed values', async () => {
  const token = await login('weewee');
  const game = await call('GET', '/views?game=WOW', { token });
  problem(game, 400, 'INVALID_QUERY_PARAMETER');
  assert.equal(game.body.detail, 'invalid query param[game]: WOW\nallowed values: [wow, lol, wow_classic, wow_forever]');
  problem(await call('GET', '/views?limit=0', { token }), 400, 'INVALID_QUERY_PARAMETER');
});

test('simple views omit null fields and use entitiesIds', async () => {
  const { body } = await call('GET', '/views', { token: await login('weewee') });
  const draft = body.records.find((v) => v.name === 'Draft');
  assert.ok(Array.isArray(draft.entitiesIds));
  assert.equal('lastSyncedAt' in draft, false);
  assert.equal('extraArguments' in draft, false);
  const guild = body.records.find((v) => v.name === 'TSALAB');
  assert.deepEqual(guild.extraArguments, { type: 'wow', isGuild: true });
});

test('view detail has typed entities with alias; others get 403, unknown 404', async () => {
  const kakoshi = await login('kakoshi');
  const view = await call('GET', '/views/Zt7mW2nR', { token: kakoshi });
  const jing = view.body.entities.find((e) => e.name === 'jing');
  assert.deepEqual(Object.keys(jing), ['type', 'id', 'name', 'region', 'realm', 'blizzardId', 'alias']);
  assert.equal(jing.alias, 'Jing (main)');
  problem(await call('GET', '/views/Zt7mW2nR', { token: await login('eric') }), 403, 'FORBIDDEN');
  const missing = await call('GET', '/views/nope', { token: kakoshi });
  problem(missing, 404, 'NOT_FOUND');
  assert.equal(missing.body.detail, 'nope');
});

test('creating a view is async: operation pending, then the view exists and is synced', async () => {
  const token = await login('eric');
  const res = await call('POST', '/views', { token, body: wowView() });
  assert.equal(res.status, 200);
  assert.equal(res.body.type, 'VIEW_TO_BE_CREATED');
  assert.match(res.body.resourceId, /^[a-zA-Z0-9]{8}$/);
  assert.equal((await call('GET', `/operations/${res.body.id}`, { token })).body.status, 'PENDING');

  assert.deepEqual(await settle(token, res.body.id), { id: res.body.id, status: 'COMPLETED' });
  const view = await call('GET', `/views/${res.body.resourceId}`, { token });
  assert.equal(view.body.entities[0].name, 'thrall'); // normalized
  assert.ok(view.body.lastSyncedAt);
});

test('characters that cannot be checked are left out of the view and listed in the completed operation', async () => {
  const token = await login('eric');
  const res = await call('POST', '/views', {
    token,
    body: wowView({ entities: [
      { type: 'wow', name: 'Thrall', region: 'eu', realm: 'zuljin' },
      { type: 'wow', name: 'Unchecked', region: 'eu', realm: 'zuljin' },
    ] }),
  });
  assert.deepEqual(await settle(token, res.body.id), {
    id: res.body.id, status: 'COMPLETED', uncheckedEntities: [{ name: 'unchecked', region: 'eu', realm: 'zuljin' }],
  });
  const view = await call('GET', `/views/${res.body.resourceId}`, { token });
  assert.deepEqual(view.body.entities.map((e) => e.name), ['thrall']);
});

test('a failing operation reports FAILED with the reason', async () => {
  const token = await login('eric');
  const res = await call('POST', '/views', {
    token, body: wowView({ entities: [{ type: 'wow', name: 'failure', region: 'eu', realm: 'zuljin' }] }),
  });
  const status = await settle(token, res.body.id);
  assert.equal(status.status, 'FAILED');
  assert.match(status.error, /failure/);
  assert.equal((await call('GET', `/views/${res.body.resourceId}`, { token })).status, 404);
});

test('request bodies are decoded strictly', async () => {
  const token = await login('eric');
  const oldDiscriminator = wowView({ entities: [{ type: 'com.kos.entities.domain.WowEntityRequest', name: 'a', region: 'eu', realm: 'r' }] });
  problem(await call('POST', '/views', { token, body: oldDiscriminator }), 400, 'BAD_REQUEST');
  problem(await call('POST', '/views', { token, body: { ...wowView(), unknown: 1 } }), 400, 'BAD_REQUEST');
  const { featured, ...missingField } = wowView();
  problem(await call('POST', '/views', { token, body: missingField }), 400, 'BAD_REQUEST');
  problem(await call('POST', '/views', { token, body: '{not json' }), 400, 'BAD_REQUEST');
  problem(await call('POST', '/views', { token, body: wowView(), contentType: 'text/plain' }), 415, 'UNSUPPORTED_MEDIA_TYPE');
});

test('view validations answer the backend problem codes', async () => {
  const token = await login('eric');
  const forever = (entities, extra = {}) => wowView({ game: 'WOW_FOREVER', entities, ...extra });
  problem(await call('POST', '/views', { token, body: wowView({ game: 'LOL' }) }), 400, 'ENTITIES_DO_NOT_MATCH_GAME');
  problem(await call('POST', '/views', {
    token, body: wowView({ entities: [{ type: 'wow', name: 'a', region: 'cn', realm: 'r' }] }),
  }), 400, 'INVALID_REGION');
  problem(await call('POST', '/views', {
    token, body: forever([{ type: 'wow_forever', name: 'a', region: 'eu' }]),
  }), 400, 'MISSING_SURNAME');
  problem(await call('POST', '/views', {
    token,
    body: forever([{ type: 'wow_forever', name: 'g', region: 'eu' }, { type: 'wow_forever', name: 'h', region: 'eu' }],
      { extraArguments: { type: 'wow', isGuild: true } }),
  }), 400, 'GUILD_VIEW_MORE_THAN_ONE_ENTITY');
  problem(await call('POST', '/views', {
    token,
    body: forever([{ type: 'wow_forever', name: 'g', surname: 's', region: 'eu' }], { extraArguments: { type: 'wow', isGuild: true } }),
  }), 400, 'GUILD_SURNAME_NOT_ALLOWED');
  problem(await call('POST', '/views', { token, body: wowView({ featured: true }) }), 403, 'CANT_FEATURE_VIEW');
  const eleven = Array.from({ length: 11 }, (_, i) => ({ type: 'wow', name: `c${i}`, region: 'eu', realm: 'r' }));
  problem(await call('POST', '/views', { token, body: wowView({ entities: eleven }) }), 400, 'TOO_MANY_ENTITIES');
});

test('users can have at most 2 views per game', async () => {
  const token = await login('eric'); // already owns one WOW view
  const first = await call('POST', '/views', { token, body: wowView() });
  await settle(token, first.body.id);
  problem(await call('POST', '/views', { token, body: wowView() }), 400, 'TOO_MANY_VIEWS');
});

test('guild views track the whole roster', async () => {
  const token = await login('weewee');
  const res = await call('POST', '/views', {
    token,
    body: wowView({ game: 'WOW_FOREVER', entities: [{ type: 'wow_forever', name: 'Ordo', region: 'eu' }], extraArguments: { type: 'wow', isGuild: true } }),
  });
  await settle(token, res.body.id);
  const view = await call('GET', `/views/${res.body.resourceId}`, { token });
  assert.ok(view.body.entities.length > 1);
  assert.deepEqual(view.body.extraArguments, { type: 'wow', isGuild: true });
});

const guildView = (overrides = {}) => wowView({
  entities: [{ type: 'wow', name: 'Method', region: 'eu', realm: 'twisting-nether' }],
  extraArguments: { type: 'wow', isGuild: true },
  ...overrides,
});
const TSALAB_VIEW = 'Rw2eY7bN';

test('guild views must be published', async () => {
  const token = await login('eric');
  const res = await call('POST', '/views', { token, body: guildView({ published: false }) });
  assert.deepEqual(res.body, { status: 400, code: 'GUILD_VIEW_MUST_BE_PUBLISHED', title: 'Guild views must be published' });
  problem(await call('POST', '/views', {
    token, body: guildView({ published: false, entities: [{ type: 'wow', name: 'a', region: 'eu', realm: 'r' }, { type: 'wow', name: 'b', region: 'eu', realm: 'r' }] }),
  }), 400, 'GUILD_VIEW_MORE_THAN_ONE_ENTITY');
  assert.equal((await call('POST', '/views', { token, body: wowView({ published: false }) })).status, 200);
});

test('guild views cannot be edited, only featured', async () => {
  const token = await login('weewee'); // admin, owner of TSALAB_VIEW
  const members = [{ type: 'wow_forever', name: 'tsalab1', surname: 'clan1', region: 'eu' }];
  const notEditable = await call('PUT', `/views/${TSALAB_VIEW}`, {
    token, body: wowView({ game: 'WOW_FOREVER', entities: members }),
  });
  assert.deepEqual(notEditable.body, {
    status: 400, code: 'GUILD_VIEW_NOT_EDITABLE', title: "Guild views can't be renamed or have their entities changed",
  });
  for (const patch of [{ name: 'Renamed' }, { entities: members }]) {
    problem(await call('PATCH', `/views/${TSALAB_VIEW}`, { token, body: { game: 'WOW_FOREVER', ...patch } }), 400, 'GUILD_VIEW_NOT_EDITABLE');
  }
  problem(await call('PATCH', `/views/${TSALAB_VIEW}`, {
    token, body: { game: 'WOW_FOREVER', published: false },
  }), 400, 'GUILD_VIEW_MUST_BE_PUBLISHED');
  for (const patch of [{ published: true }, { featured: true }]) {
    const res = await call('PATCH', `/views/${TSALAB_VIEW}`, { token, body: { game: 'WOW_FOREVER', ...patch } });
    assert.equal(res.status, 200, JSON.stringify(res.body));
    assert.equal((await settle(token, res.body.id)).status, 'COMPLETED');
  }
  const view = (await call('GET', `/views/${TSALAB_VIEW}`, { token })).body;
  assert.equal(view.featured, true);
  assert.notEqual(view.name, 'Renamed');
});

test('creating the view of a tracked guild joins it as one more owner', async () => {
  const eric = await login('eric');
  const kakoshi = await login('kakoshi');
  const weewee = await login('weewee');
  const created = await call('POST', '/views', { token: eric, body: guildView() });
  await settle(eric, created.body.id);
  const viewId = created.body.resourceId;

  const joined = await call('POST', '/views', {
    token: kakoshi, body: guildView({ entities: [{ type: 'wow', name: 'METHOD', region: 'EU', realm: 'Twisting-Nether' }] }),
  });
  assert.equal(joined.status, 200, JSON.stringify(joined.body));
  assert.equal(joined.body.type, 'VIEW_OWNER_TO_BE_JOINED');
  assert.equal(joined.body.resourceId, viewId);
  assert.equal((await settle(kakoshi, joined.body.id)).status, 'COMPLETED');
  assert.deepEqual((await call('GET', `/views/${viewId}`, { token: kakoshi })).body.owners, ['eric', 'kakoshi']);

  const again = await call('POST', '/views', { token: kakoshi, body: guildView() });
  assert.deepEqual(again.body, { status: 409, code: 'ALREADY_VIEW_OWNER', title: "Already an owner of the view", detail: viewId });
  problem(await call('POST', '/views', { token: kakoshi, body: guildView({ published: false }) }), 400, 'GUILD_VIEW_MUST_BE_PUBLISHED');

  const otherRealm = await call('POST', '/views', {
    token: weewee, body: guildView({ entities: [{ type: 'wow', name: 'Method', region: 'eu', realm: 'tarren-mill' }] }),
  });
  assert.equal(otherRealm.body.type, 'VIEW_TO_BE_CREATED');
  assert.notEqual(otherRealm.body.resourceId, viewId);
  const otherGame = await call('POST', '/views', {
    token: weewee, body: guildView({ game: 'WOW_CLASSIC', extraArguments: { type: 'wow_classic', mode: 'ERA', isGuild: true } }),
  });
  assert.equal(otherGame.body.type, 'VIEW_TO_BE_CREATED');

  const tsalab = await call('POST', '/views', {
    token: eric, body: wowView({ game: 'WOW_FOREVER', entities: [{ type: 'wow_forever', name: 'Tsalab', region: 'eu' }], extraArguments: { type: 'wow', isGuild: true } }),
  });
  assert.equal(tsalab.body.resourceId, TSALAB_VIEW);
});

test('the data of a view has the group needed to join it, or null', async () => {
  const service = await login('service');
  const eric = await login('eric');
  const classic = await call('POST', '/views', {
    token: eric,
    body: guildView({ game: 'WOW_CLASSIC', extraArguments: { type: 'wow_classic', mode: 'ERA', isGuild: true } }),
  });
  await settle(eric, classic.body.id);
  for (const path of ['data', 'cached-data']) {
    const groupOf = async (id) => (await call('GET', `/views/${id}/${path}`, { token: service })).body.group;
    assert.equal(await groupOf('lol-view'), null);
    const { blizzardId: foreverId, ...forever } = await groupOf(TSALAB_VIEW);
    assert.deepEqual(forever, { type: 'wow_forever', name: 'tsalab', region: 'eu' });
    const { blizzardId: classicId, ...guild } = await groupOf(classic.body.resourceId);
    assert.deepEqual(guild, { type: 'wow', name: 'method', realm: 'twisting-nether', region: 'eu', mode: 'ERA' });
    assert.ok(Number.isInteger(foreverId) && Number.isInteger(classicId));
  }
});

test('joining a guild view counts towards the maximum number of views, after checking the user is not an owner', async () => {
  const eric = await login('eric'); // already owns one WOW view
  const weewee = await login('weewee');
  const tracked = await call('POST', '/views', { token: weewee, body: guildView() });
  await settle(weewee, tracked.body.id);
  const own = await call('POST', '/views', { token: eric, body: guildView({ entities: [{ type: 'wow', name: 'Echo', region: 'eu', realm: 'tarren-mill' }] }) });
  await settle(eric, own.body.id);

  problem(await call('POST', '/views', { token: eric, body: guildView() }), 400, 'TOO_MANY_VIEWS');
  const alreadyOwner = await call('POST', '/views', {
    token: eric, body: guildView({ entities: [{ type: 'wow', name: 'Echo', region: 'eu', realm: 'tarren-mill' }] }),
  });
  problem(alreadyOwner, 409, 'ALREADY_VIEW_OWNER');
});

test('a classic guild is tracked once per mode', async () => {
  const token = await login('weewee');
  const eric = await login('eric');
  const classicGuild = (mode) => guildView({
    game: 'WOW_CLASSIC',
    entities: [{ type: 'wow', name: 'Sanxei Guild', region: 'eu', realm: 'nightslayer' }],
    extraArguments: { type: 'wow_classic', mode, isGuild: true },
  });
  const created = await call('POST', '/views', { token, body: classicGuild('ERA') });
  await settle(token, created.body.id);
  const sameMode = await call('POST', '/views', { token: eric, body: classicGuild('ERA') });
  assert.equal(sameMode.body.resourceId, created.body.resourceId);
  const otherMode = await call('POST', '/views', { token: eric, body: classicGuild('ANNIVERSARY') });
  assert.equal(otherMode.body.type, 'VIEW_TO_BE_CREATED', JSON.stringify(otherMode.body));

  const guildExists = (mode) => call('POST', '/entities/exists/guild', {
    token, body: { name: 'Sanxei Guild', region: 'eu', realm: 'nightslayer', game: 'WOW_CLASSIC', mode },
  });
  const era = await guildExists('ERA');
  assert.equal(era.body.viewId, created.body.resourceId);
  assert.equal(era.body.guild.mode, 'ERA');
  assert.equal((await guildExists('ERA_HARDCORE')).body.viewId, null);
});

test('an owner deleting a guild view leaves it, and the last one to leave deletes it', async () => {
  const eric = await login('eric');
  const kakoshi = await login('kakoshi');
  const created = await call('POST', '/views', { token: eric, body: guildView() });
  await settle(eric, created.body.id);
  const viewId = created.body.resourceId;
  await settle(kakoshi, (await call('POST', '/views', { token: kakoshi, body: guildView() })).body.id);

  const left = await call('DELETE', `/views/${viewId}`, { token: eric });
  assert.equal(left.body.type, 'VIEW_OWNER_TO_BE_LEFT');
  assert.equal((await settle(eric, left.body.id)).status, 'COMPLETED');
  assert.deepEqual((await call('GET', `/views/${viewId}`, { token: kakoshi })).body.owners, ['kakoshi']);
  problem(await call('GET', `/views/${viewId}`, { token: eric }), 403, 'FORBIDDEN');

  const lastLeft = await call('DELETE', `/views/${viewId}`, { token: kakoshi });
  assert.equal((await settle(kakoshi, lastLeft.body.id)).status, 'COMPLETED');
  problem(await call('GET', `/views/${viewId}`, { token: kakoshi }), 404, 'NOT_FOUND');
  const events = (await call('GET', `/operations/${lastLeft.body.id}/events`, { token: await login('weewee') })).body;
  assert.deepEqual(events.map((e) => e.eventType), ['viewOwnerToBeLeft', 'viewDeleted']);
  assert.deepEqual(events[1].data.owners, ['kakoshi']);
});

test('someone who can delete any view deletes a guild view for every owner', async () => {
  const eric = await login('eric');
  const kakoshi = await login('kakoshi');
  const created = await call('POST', '/views', { token: eric, body: guildView() });
  await settle(eric, created.body.id);
  const viewId = created.body.resourceId;
  await settle(kakoshi, (await call('POST', '/views', { token: kakoshi, body: guildView() })).body.id);

  const weewee = await login('weewee');
  const deleted = await call('DELETE', `/views/${viewId}`, { token: weewee });
  assert.equal(deleted.body.type, 'VIEW_TO_BE_DELETED');
  await settle(weewee, deleted.body.id);
  problem(await call('GET', `/views/${viewId}`, { token: weewee }), 404, 'NOT_FOUND');
});

test('deleting a guild view frees its guild', async () => {
  const token = await login('weewee');
  const deleted = await call('DELETE', `/views/${TSALAB_VIEW}`, { token });
  await settle(token, deleted.body.id);
  const exists = await call('POST', '/entities/exists/guild', { token, body: { name: 'tsalab', region: 'eu', game: 'WOW_FOREVER' } });
  assert.equal(exists.body.viewId, null);
  assert.equal(exists.body.guild.name, 'tsalab');
  const recreated = await call('POST', '/views', {
    token, body: wowView({ game: 'WOW_FOREVER', entities: [{ type: 'wow_forever', name: 'TSALAB', region: 'eu' }], extraArguments: { type: 'wow', isGuild: true } }),
  });
  assert.equal(recreated.status, 200, JSON.stringify(recreated.body));
  assert.equal((await settle(token, recreated.body.id)).status, 'COMPLETED');
});

const classicView = (extraArguments, overrides = {}) => wowView({
  game: 'WOW_CLASSIC',
  entities: [{ type: 'wow', name: 'Marielle', region: 'eu', realm: 'soulseeker' }],
  ...(extraArguments !== undefined && { extraArguments }),
  ...overrides,
});

test('classic views need extraArguments of type wow_classic with a known mode', async () => {
  const token = await login('weewee');
  for (const extra of [undefined, null, { type: 'wow', isGuild: false }, { type: 'wow_classic', mode: 'DEFAULT' }]) {
    const res = await call('POST', '/views', { token, body: classicView(extra) });
    assert.deepEqual(res.body, {
      status: 400, code: 'CLASSIC_MODE_REQUIRED', title: 'WoW Classic views require wow_classic extra arguments with a mode',
    });
  }
  for (const extra of [{ type: 'wow_classic' }, { type: 'wow_classic', mode: 'TBC' }]) {
    problem(await call('POST', '/views', { token, body: classicView(extra) }), 400, 'BAD_REQUEST');
  }
  problem(await call('POST', '/views', {
    token, body: wowView({ extraArguments: { type: 'wow_classic', mode: 'ERA' } }),
  }), 400, 'EXTRA_ARGUMENTS_WRONG_TYPE');
  problem(await call('POST', '/views', {
    token,
    body: classicView({ type: 'wow_classic', mode: 'ERA', isGuild: true }, {
      entities: [{ type: 'wow', name: 'a', region: 'eu', realm: 'r' }, { type: 'wow', name: 'b', region: 'eu', realm: 'r' }],
    }),
  }), 400, 'GUILD_VIEW_MORE_THAN_ONE_ENTITY');
});

test('classic view entities take the view mode, and the mode cannot be edited', async () => {
  const token = await login('weewee');
  const res = await call('POST', '/views', {
    token,
    body: classicView({ type: 'wow_classic', mode: 'ANNIVERSARY' }, {
      entities: [{ type: 'wow', name: 'Marielle', region: 'eu', realm: 'soulseeker', mode: 'ERA' }],
    }),
  });
  await settle(token, res.body.id);
  const id = res.body.resourceId;
  const view = (await call('GET', `/views/${id}`, { token })).body;
  assert.deepEqual(view.extraArguments, { type: 'wow_classic', mode: 'ANNIVERSARY', isGuild: false });
  assert.deepEqual(Object.keys(view.entities[0]), ['type', 'id', 'name', 'region', 'realm', 'blizzardId', 'mode', 'alias']);
  assert.equal(view.entities[0].mode, 'ANNIVERSARY');
  const simple = (await call('GET', '/views?game=wow_classic', { token })).body.records.find((v) => v.id === id);
  assert.deepEqual(simple.extraArguments, view.extraArguments);

  const edit = await call('PUT', `/views/${id}`, {
    token,
    body: classicView({ type: 'wow_classic', mode: 'ERA' }, { entities: [{ type: 'wow', name: 'Pikante', region: 'eu', realm: 'soulseeker' }] }),
  });
  await settle(token, edit.body.id);
  const patch = await call('PATCH', `/views/${id}`, {
    token, body: { game: 'WOW_CLASSIC', entities: [...view.entities.map(({ name, region, realm }) => ({ type: 'wow', name, region, realm })), { type: 'wow', name: 'Kakoshi', region: 'eu', realm: 'soulseeker' }] },
  });
  await settle(token, patch.body.id);
  const edited = (await call('GET', `/views/${id}`, { token })).body;
  assert.deepEqual(edited.extraArguments, { type: 'wow_classic', mode: 'ANNIVERSARY', isGuild: false });
  assert.deepEqual(edited.entities.map((e) => [e.name, e.mode]), [['marielle', 'ANNIVERSARY'], ['kakoshi', 'ANNIVERSARY']]);
});

test('the same character in two classic modes is two entities', async () => {
  const token = await login('weewee');
  const res = await call('POST', '/views', {
    token, body: classicView({ type: 'wow_classic', mode: 'ERA' }, { entities: [{ type: 'wow', name: 'Marielle', region: 'eu', realm: 'soulseeker' }] }),
  });
  await settle(token, res.body.id);
  const era = (await call('GET', `/views/${res.body.resourceId}`, { token })).body.entities[0];
  const hardcore = (await call('GET', '/views/wow-classic-view', { token })).body.entities.find((e) => e.name === 'marielle');
  assert.equal(hardcore.mode, 'ERA_HARDCORE');
  assert.equal(era.mode, 'ERA');
  assert.notEqual(era.id, hardcore.id);
  const tracked = (await call('GET', '/entities/tracked?game=wow_classic&name=marielle', { token })).body.records;
  assert.deepEqual(tracked.map((r) => r.entity.mode).sort(), ['ERA', 'ERA_HARDCORE']);

  const retail = (await call('GET', '/views/Zt7mW2nR', { token })).body.entities[0];
  assert.equal('mode' in retail, false);
});

test('edit, patch and delete go through operations', async () => {
  const token = await login('kakoshi');
  const id = 'Zt7mW2nR';
  const edit = await call('PUT', `/views/${id}`, {
    token,
    body: wowView({ name: 'Renamed', featured: true, entities: [{ type: 'wow', name: 'jing', region: 'eu', realm: 'zuljin', alias: 'J' }] }),
  });
  assert.equal(edit.body.type, 'VIEW_TO_BE_EDITED');
  assert.equal('resourceId' in edit.body, false);
  await settle(token, edit.body.id);
  const edited = (await call('GET', `/views/${id}`, { token })).body;
  assert.equal(edited.name, 'Renamed');
  assert.deepEqual(edited.entities.map((e) => [e.name, e.alias]), [['jing', 'J']]);

  problem(await call('PATCH', `/views/${id}`, { token, body: { featured: false, game: 'WOW' } }), 403, 'CANT_FEATURE_VIEW');
  const patch = await call('PATCH', `/views/${id}`, { token, body: { published: false, game: 'WOW' } });
  await settle(token, patch.body.id);
  assert.equal((await call('GET', `/views/${id}`, { token })).body.published, false);

  const del = await call('DELETE', `/views/${id}`, { token });
  assert.equal(del.body.type, 'VIEW_OWNER_TO_BE_LEFT');
  await settle(token, del.body.id);
  assert.equal((await call('GET', `/views/${id}`, { token })).status, 404);
});

test('entity aliases are trimmed, blank ones dropped and long ones rejected', async () => {
  const token = await login('kakoshi');
  const id = 'Zt7mW2nR';
  const jing = (alias) => ({ type: 'wow', name: 'jing', region: 'eu', realm: 'zuljin', alias });
  const thrall = (alias) => ({ type: 'wow', name: 'thrall', region: 'eu', realm: 'zuljin', alias });
  const tooLong = jing(`  ${'a'.repeat(49)}  `);
  problem(await call('POST', '/views', { token, body: wowView({ entities: [tooLong] }) }), 400, 'ALIAS_TOO_LONG');
  problem(await call('PUT', `/views/${id}`, { token, body: wowView({ featured: true, entities: [tooLong] }) }), 400, 'ALIAS_TOO_LONG');
  problem(await call('PATCH', `/views/${id}`, { token, body: { game: 'WOW', entities: [tooLong] } }), 400, 'ALIAS_TOO_LONG');
  const problemBody = (await call('POST', '/views', { token, body: wowView({ entities: [tooLong] }) })).body;
  assert.deepEqual(problemBody, { status: 400, code: 'ALIAS_TOO_LONG', title: 'Alias must be at most 48 characters' });

  const patch = await call('PATCH', `/views/${id}`, {
    token, body: { game: 'WOW', entities: [jing(`  ${'b'.repeat(48)}  `), thrall('   ')] },
  });
  await settle(token, patch.body.id);
  const entities = (await call('GET', `/views/${id}`, { token })).body.entities;
  assert.deepEqual(entities.map((e) => [e.name, e.alias]), [['jing', 'b'.repeat(48)], ['thrall', null]]);
});

test('users cannot edit or delete views of others', async () => {
  const token = await login('eric');
  const id = 'Zt7mW2nR';
  problem(await call('PUT', `/views/${id}`, { token, body: wowView() }), 403, 'FORBIDDEN');
  problem(await call('DELETE', `/views/${id}`, { token }), 403, 'FORBIDDEN');
});

test('view data: typed payload per game, unpublished views and missing activity', async () => {
  const service = await login('service');
  const games = {
    'wow-classic-view': 'wow_classic',
    'lol-view': 'lol',
    'Zt7mW2nR': 'wow',
    'm9TjX5uK': 'wow_forever',
  };
  for (const [id, type] of Object.entries(games)) {
    const data = await call('GET', `/views/${id}/data`, { token: service });
    assert.equal(data.status, 200);
    assert.ok(data.body.data.length > 0);
    assert.ok(data.body.data.every((d) => d.type === type), id);
    assert.equal((await call('GET', `/views/${id}/cached-data`, { token: service })).status, 200);
  }
  for (const path of ['data', 'cached-data']) {
    const wow = (await call('GET', `/views/Zt7mW2nR/${path}`, { token: service })).body.data;
    assert.ok(wow.every((d) => 'alias' in d));
    assert.equal(wow.find((d) => d.name.toLowerCase() === 'jing').alias, 'Jing (main)');
    assert.equal(wow.filter((d) => d.alias === null).length, wow.length - 1);
  }
  const lol = (await call('GET', '/views/lol-view/data', { token: service })).body.data[0];
  assert.ok(Object.keys(lol.leagues).every((k) => ['SOLO_Q', 'FLEX_Q'].includes(k)));
  problem(await call('GET', '/views/c8HvF3zA/data', { token: service }), 400, 'VIEW_NOT_PUBLISHED');
  problem(await call('GET', '/views/lol-view/data', { token: await login('eric') }), 403, 'FORBIDDEN');
});

test('classic and forever characters carry an appearance matching their race, or none', async () => {
  const service = await login('service');
  const raceIds = { Human: 1, Orc: 2, Dwarf: 3, 'Night Elf': 4, Undead: 5, Tauren: 6, Gnome: 7, Troll: 8 };
  const slots = ['HEAD', 'SHOULDER', 'SHIRT', 'CHEST', 'WAIST', 'LEGS', 'FEET', 'WRIST', 'HANDS', 'BACK', 'MAIN_HAND',
    'OFF_HAND', 'RANGED', 'TABARD'];
  const views = ['wow-classic-view', 'Qp6sD1fG', 'm9TjX5uK'];
  for (const id of views) {
    for (const path of ['data', 'cached-data']) {
      const characters = (await call('GET', `/views/${id}/${path}`, { token: service })).body.data;
      for (const { appearance, race } of characters.filter((c) => c.appearance != null)) {
        assert.deepEqual(Object.keys(appearance), ['raceId', 'customizations', 'items']);
        assert.equal(appearance.raceId, raceIds[race]);
        assert.ok(appearance.customizations.length > 0);
        assert.ok(appearance.customizations.every((c) => Object.keys(c).join() === 'optionId,choiceId' &&
          Number.isInteger(c.optionId) && Number.isInteger(c.choiceId)));
        assert.ok(appearance.items.length > 0);
        assert.ok(appearance.items.every((i) => Object.keys(i).join() === 'itemId,slot' &&
          Number.isInteger(i.itemId) && slots.includes(i.slot)));
      }
      assert.ok(characters.some((c) => c.appearance != null), id);
    }
  }
  const classic = (await call('GET', '/views/wow-classic-view/data', { token: service })).body.data;
  assert.equal(classic.find((c) => c.name === 'GelatoAlbert').appearance, undefined);
  assert.equal(classic.find((c) => c.name === 'Marielle').appearance.raceId, 3);
});

test('forever characters carry an active and an inactive talent group', async () => {
  const service = await login('service');
  const characters = (await call('GET', '/views/m9TjX5uK/data', { token: service })).body.data;
  assert.ok(characters.length > 0);
  for (const { talentGroups, talents } of characters) {
    assert.equal(talents, undefined);
    assert.deepEqual(talentGroups.map((g) => g.active), [true, false]);
    assert.ok(talentGroups.every((g) => Object.keys(g).join() === 'active,specializations' && g.specializations.length > 0));
  }
});

// --- Operations ------------------------------------------------------------------------------

test('operations are visible to their owner and to whoever can see any', async () => {
  const eric = await login('eric');
  const { body } = await call('POST', '/views', { token: eric, body: wowView() });
  problem(await call('GET', `/operations/${body.id}`, { token: await login('kakoshi') }), 404, 'NOT_FOUND');
  assert.equal((await call('GET', `/operations/${body.id}`, { token: await login('weewee') })).status, 200);
});

const SEED_OPERATIONS = [
  'a9b8c7d6-4e5f-4a1b-8c2d-3e4f5a6b7c8d', 'f2a4c6e8-5b7d-4e9f-8a0c-1d2e3f4a5b6c', 'e4c6a8b0-3d5f-4a7c-9e1b-2c3d4e5f6a7b',
  '8e2d4b6a-1c3f-4a5e-9b7d-0f6a2c4e8d31', 'd1f3b5a7-2c4e-4f6a-8b9c-0e1d2f3a4b5c', 'c7a2d4e6-1b3f-4c5a-9d8e-7f6a5b4c3d21',
  'b3e1f6a2-9c4d-4e7b-8a1f-2d5c6e7f8a90', '3f1c9a2e-7b4d-4e8f-a1c6-5d2e8f9b0a17',
];
const ids = (res) => res.body.records.map((o) => o.id);

test('operations and their events need get operations', async () => {
  for (const path of ['/operations', `/operations/${SEED_OPERATIONS[0]}/events`]) {
    assert.equal((await call('GET', path)).status, 401);
    assert.equal((await call('GET', path, { token: 'garbage' })).status, 401);
    problem(await call('GET', path, { token: await login('eric') }), 403, 'FORBIDDEN');
    problem(await call('GET', path, { token: await login('service') }), 403, 'FORBIDDEN');
  }
  const invalid = await call('GET', '/operations?limit=0', { token: await login('weewee') });
  problem(invalid, 400, 'INVALID_QUERY_PARAMETER');
  assert.equal(invalid.body.detail, 'invalid query param[limit]: 0\nallowed values: [a positive integer]');
});

test('operations are listed newest first with filters, paging and metadata', async () => {
  const token = await login('weewee');
  const all = await call('GET', '/operations', { token });
  assert.deepEqual(Object.keys(all.body), ['records']);
  assert.deepEqual(ids(all), SEED_OPERATIONS);
  const created = all.body.records.find((o) => o.id === 'd1f3b5a7-2c4e-4f6a-8b9c-0e1d2f3a4b5c');
  assert.deepEqual(Object.keys(created), ['id', 'owner', 'aggregateRoot', 'type', 'status', 'startedAt', 'lastEventAt', 'eventCount']);
  assert.equal(created.type, 'viewToBeCreated');
  assert.equal(created.eventCount, 3);
  assert.ok(created.startedAt < created.lastEventAt);
  assert.equal(new Date(created.startedAt).toISOString(), created.startedAt);
  assert.deepEqual(all.body.records.map((o) => o.status),
    ['PENDING', 'COMPLETED', 'COMPLETED', 'FAILED', 'COMPLETED', 'FAILED', 'COMPLETED', 'FAILED']);

  assert.deepEqual(ids(await call('GET', '/operations?owner=eric', { token })), [SEED_OPERATIONS[1], SEED_OPERATIONS[3]]);
  assert.deepEqual(ids(await call('GET', '/operations?aggregateRoot=/entity/', { token })),
    [SEED_OPERATIONS[0], SEED_OPERATIONS[6], SEED_OPERATIONS[7]]);
  assert.deepEqual(ids(await call('GET', `/operations?operationId=${SEED_OPERATIONS[2]}`, { token })), [SEED_OPERATIONS[2]]);

  const page = await call('GET', '/operations?page=2&limit=3&include=metadata', { token });
  assert.deepEqual(page.body.metadata, { totalCount: 8 });
  assert.deepEqual(ids(page), SEED_OPERATIONS.slice(3, 6));
  const filtered = await call('GET', '/operations?owner=service&limit=1&include=metadata', { token });
  assert.deepEqual(filtered.body.metadata, { totalCount: 3 });
  assert.deepEqual(ids(filtered), [SEED_OPERATIONS[0]]);
});

test('operation events are ordered by version and point to the event that caused them', async () => {
  const token = await login('weewee');
  const created = (await call('GET', '/operations/d1f3b5a7-2c4e-4f6a-8b9c-0e1d2f3a4b5c/events', { token })).body;
  assert.deepEqual(Object.keys(created[0]), ['version', 'eventType', 'causedBy', 'timestamp', 'data']);
  assert.deepEqual(created.map((e) => [e.version, e.eventType, e.causedBy]),
    [[1240, 'viewToBeCreated', null], [1241, 'viewCreated', 1240], [1242, 'viewSyncCompleted', 1241]]);
  assert.deepEqual(created[2].data,
    { type: 'com.kos.eventsourcing.events.ViewSyncCompletedEvent', viewId: 'Qp6sD1fG' });

  const branched = (await call('GET', '/operations/f2a4c6e8-5b7d-4e9f-8a0c-1d2e3f4a5b6c/events', { token })).body;
  assert.deepEqual(branched.filter((e) => e.causedBy === 1255).map((e) => e.eventType), ['operationFailed', 'viewSyncCompleted']);

  const failed = (await call('GET', '/operations/c7a2d4e6-1b3f-4c5a-9d8e-7f6a5b4c3d21/events', { token })).body;
  assert.equal(failed[1].causedBy, failed[0].version);
  assert.deepEqual(Object.keys(failed[1].data.error), ['eventType', 'version', 'payload', 'stackTrace', 'message']);
  assert.deepEqual([failed[1].data.error.eventType, failed[1].data.error.version], ['VIEW_TO_BE_EDITED', 1238]);
  assert.deepEqual(failed[1].data.error.payload, failed[0].data);

  const skipped = (await call('GET', '/operations/3f1c9a2e-7b4d-4e8f-a1c6-5d2e8f9b0a17/events', { token })).body;
  assert.deepEqual(skipped.map((e) => [e.eventType, e.causedBy]), [['requestToBeSynced', null], ['operationFailed', 1234]]);

  const missing = await call('GET', '/operations/nope/events', { token });
  problem(missing, 404, 'NOT_FOUND');
  assert.equal(missing.body.detail, 'nope');
});

test('operations started through the API record their events as they progress', async () => {
  const eric = await login('eric');
  const token = await login('weewee');
  const eventsOf = async (id) => (await call('GET', `/operations/${id}/events`, { token })).body;

  const created = (await call('POST', '/views', { token: eric, body: wowView() })).body;
  assert.deepEqual((await eventsOf(created.id)).map((e) => e.eventType), ['viewToBeCreated']);
  await settle(eric, created.id);
  const events = await eventsOf(created.id);
  assert.deepEqual(events.map((e) => e.eventType), ['viewToBeCreated', 'viewCreated', 'viewSyncCompleted']);
  assert.deepEqual(events.map((e) => e.causedBy), [null, events[0].version, events[1].version]);
  assert.equal(events[1].data.id, created.resourceId);
  const [listed] = (await call('GET', '/operations', { token })).body.records;
  assert.deepEqual([listed.id, listed.owner, listed.aggregateRoot, listed.type, listed.status, listed.eventCount],
    [created.id, 'eric', `/views/${created.resourceId}`, 'viewToBeCreated', 'COMPLETED', 3]);

  const failing = (await call('POST', '/views', {
    token, body: wowView({ entities: [{ type: 'wow', name: 'failure', region: 'eu', realm: 'zuljin' }] }),
  })).body;
  const status = await settle(token, failing.id);
  const [request, failed] = await eventsOf(failing.id);
  assert.deepEqual([failed.eventType, failed.causedBy], ['operationFailed', request.version]);
  assert.deepEqual([failed.data.error.eventType, failed.data.error.version, failed.data.error.message],
    ['VIEW_TO_BE_CREATED', request.version, status.error]);

  const deleted = (await call('DELETE', `/views/${created.resourceId}`, { token: eric })).body;
  await settle(eric, deleted.id);
  assert.deepEqual((await eventsOf(deleted.id)).map((e) => e.eventType), ['viewOwnerToBeLeft', 'viewDeleted']);
});

// --- Entities --------------------------------------------------------------------------------

test('entity search returns cached data or a sync operation', async () => {
  const token = await login('service');
  const unknown = await call('GET', '/entities?game=wow&name=Newchar&region=eu&realm=zuljin', { token });
  assert.equal(unknown.body.data, null);
  assert.equal(unknown.body.operation.type, 'REQUEST_TO_BE_SYNCED');
  await settle(token, unknown.body.operation.id);
  const known = await call('GET', '/entities?game=wow&name=newchar&region=eu&realm=zuljin', { token });
  assert.equal(known.body.data.type, 'wow');
  assert.equal(known.body.operation, null);

  const missing = await call('GET', '/entities?game=lol&name=x', { token });
  problem(missing, 400, 'BAD_REQUEST');
  assert.equal(missing.body.detail, 'Incorrect search parameters for lol entity: name: x, tag: null');
  problem(await call('GET', '/entities?game=wow&name=a&region=cn&realm=r', { token }), 400, 'BAD_REQUEST');
  problem(await call('GET', '/entities?game=wow&name=a&region=eu&realm=r', { token: await login('eric') }), 403, 'FORBIDDEN');
});

test('the data of an entity is the saved one and never starts a sync', async () => {
  const token = await login('service');
  const [tracked] = (await call('GET', '/entities/tracked?game=wow&name=osbornetank', { token: await login('weewee') })).body.records;
  const known = await call('GET', `/entities/data?game=wow&name=${tracked.entity.name}&region=${tracked.entity.region}&realm=${tracked.entity.realm}`, { token });
  assert.equal(known.status, 200);
  assert.deepEqual(Object.keys(known.body), ['data', 'lastSyncedAt']);
  assert.equal(known.body.data.type, 'wow');
  assert.equal(known.body.lastSyncedAt, tracked.lastCachedAt);

  problem(await call('GET', '/entities/data?game=wow&name=neverseen&region=eu&realm=zuljin', { token }), 404, 'NOT_FOUND');
  problem(await call('GET', '/entities/data?game=wow&name=a&region=eu', { token }), 400, 'BAD_REQUEST');
  problem(await call('GET', '/entities/data?game=wow&name=a&region=eu&realm=r', { token: await login('eric') }), 403, 'FORBIDDEN');
});

test('searching by name answers the characters that start with it', async () => {
  const token = await login('service');
  const { status, body } = await call('GET', '/entities/search?game=wow&name=OSB', { token });
  assert.equal(status, 200);
  assert.ok(body.records.length > 0);
  assert.ok(body.records.every((r) => r.name.startsWith('osb')));
  assert.deepEqual(Object.keys(body.records[0]), ['type', 'name', 'region', 'realm', 'summary']);
  assert.equal(body.records[0].type, 'wow');
  const { name, region, realm, summary } = body.records[0];
  const { data } = (await call('GET', `/entities/data?game=wow&name=${name}&region=${region}&realm=${realm}`, { token })).body;
  assert.deepEqual(summary, { class: data.class, score: data.score });
  const [neverSynced] = (await call('GET', '/entities/search?game=wow&name=tarjador', { token })).body.records;
  assert.equal(neverSynced.summary, null);
  assert.deepEqual((await call('GET', '/entities/search?game=wow&name=zzzz', { token })).body, { records: [] });

  problem(await call('GET', '/entities/search?game=wow&name=o', { token }), 400, 'BAD_REQUEST');
  problem(await call('GET', '/entities/search?game=wow', { token }), 400, 'BAD_REQUEST');
  problem(await call('GET', '/entities/search?game=lol&name=osb', { token }), 400, 'BAD_REQUEST');
  problem(await call('GET', '/entities/search?name=osb', { token }), 400, 'INVALID_QUERY_PARAMETER');
  problem(await call('GET', '/entities/search?game=wow&name=osb', { token: await login('eric') }), 403, 'FORBIDDEN');
});

test('searching WoW Forever characters also takes the start of the surname', async () => {
  const token = await login('service');
  const search = async (text) =>
    (await call('GET', `/entities/search?game=wow_forever&name=${encodeURIComponent(text)}`, { token })).body.records;
  const [found] = await search('sanxei');
  assert.deepEqual(Object.keys(found), ['type', 'name', 'surname', 'region', 'summary']);
  assert.equal(found.type, 'wow_forever');
  assert.deepEqual(Object.keys(found.summary), ['characterClass', 'level', 'ruleset']);
  assert.deepEqual(await search(`Sanxei ${found.surname.slice(0, 2)}`), [found]);
  assert.deepEqual(await search('sanxei zzz'), []);
});

test('syncing a character answers its fresh data, and every failure has its code', async () => {
  const token = await login('service');
  const sync = (name, extra = {}, as = token) => call('POST', '/entities/sync', {
    token: as, body: { game: 'WOW', entity: { type: 'wow', name, region: 'eu', realm: 'zuljin' }, ...extra },
  });
  const synced = await sync('Ondemand');
  assert.equal(synced.status, 200);
  assert.deepEqual(Object.keys(synced.body), ['data', 'lastSyncedAt']);
  assert.equal(synced.body.data.type, 'wow');
  assert.deepEqual((await sync('ondemand')).body, synced.body); // Under 15 minutes old: not synced again
  assert.deepEqual((await call('GET', '/entities/data?game=wow&name=ondemand&region=eu&realm=zuljin', { token })).body, synced.body);

  problem(await sync('notfound'), 404, 'NOT_FOUND');
  problem(await sync('nodata'), 404, 'ENTITY_WITHOUT_DATA');
  problem(await sync('syncing'), 409, 'ENTITY_ALREADY_SYNCING');
  problem(await sync('busy'), 503, 'TOO_MANY_ENTITY_SYNCS');
  problem(await sync('unavailable'), 503, 'THIRD_PARTY_UNAVAILABLE');
  problem(await sync('a', { game: 'WOW_CLASSIC' }), 400, 'BAD_REQUEST');
  problem(await sync('a', { entity: { type: 'lol', name: 'a', tag: 'b' } }), 400, 'ENTITIES_DO_NOT_MATCH_GAME');
  problem(await sync('a', { entity: { type: 'wow', name: 'a', region: 'cn', realm: 'r' } }), 400, 'INVALID_REGION');
  problem(await sync('a', {}, await login('eric')), 403, 'FORBIDDEN');
});

test('syncing a WoW Forever character answers its fresh data and needs its surname', async () => {
  const token = await login('service');
  const sync = (entity) => call('POST', '/entities/sync', {
    token, body: { game: 'WOW_FOREVER', entity: { type: 'wow_forever', region: 'eu', ...entity } },
  });
  const synced = await sync({ name: 'Ondemand', surname: 'Tarde' });
  assert.equal(synced.status, 200);
  assert.equal(synced.body.data.type, 'wow_forever');
  const saved = await call('GET', '/entities/data?game=wow_forever&name=ondemand&surname=tarde&region=eu', { token });
  assert.deepEqual(saved.body, synced.body);
  problem(await sync({ name: 'Ondemand' }), 400, 'MISSING_SURNAME');
});

test('classic entity search needs a mode', async () => {
  const token = await login('service');
  const hardcore = await call('GET', '/entities?game=wow_classic&name=marielle&region=eu&realm=soulseeker&mode=ERA_HARDCORE', { token });
  assert.equal(hardcore.body.data.type, 'wow_classic');
  assert.equal(hardcore.body.operation, null);
  const anniversary = await call('GET', '/entities?game=wow_classic&name=marielle&region=eu&realm=soulseeker&mode=ANNIVERSARY', { token });
  assert.equal(anniversary.body.data, null);
  assert.equal(anniversary.body.operation.type, 'REQUEST_TO_BE_SYNCED');

  const missing = await call('GET', '/entities?game=wow_classic&name=marielle&region=eu&realm=soulseeker', { token });
  problem(missing, 400, 'BAD_REQUEST');
  assert.equal(missing.body.detail, 'Incorrect search parameters for wow classic entity: name: marielle, realm: soulseeker, region: eu, mode: null');
  problem(await call('GET', '/entities?game=wow_classic&name=marielle&region=eu&realm=soulseeker&mode=era', { token }), 400, 'BAD_REQUEST');
});

test('tracked entities need get any entities and validate query params first', async () => {
  problem(await call('GET', '/entities/tracked?game=wow', { token: await login('eric') }), 403, 'FORBIDDEN');
  const eric = await login('eric');
  const missing = await call('GET', '/entities/tracked', { token: eric });
  problem(missing, 400, 'INVALID_QUERY_PARAMETER');
  assert.equal(missing.body.detail, 'invalid query param[game]: null\nallowed values: [wow, lol, wow_classic, wow_forever]');
  const invalid = await call('GET', '/entities/tracked?game=WOW', { token: eric });
  problem(invalid, 400, 'INVALID_QUERY_PARAMETER');
  assert.equal(invalid.body.detail, 'invalid query param[game]: WOW\nallowed values: [wow, lol, wow_classic, wow_forever]');
  problem(await call('GET', '/entities/tracked?game=wow&limit=0', { token: eric }), 400, 'INVALID_QUERY_PARAMETER');
  problem(await call('GET', '/entities/tracked?game=wow&page=x', { token: eric }), 400, 'INVALID_QUERY_PARAMETER');
});

test('tracked entities: shape, never cached first, then oldest cache, ties by id', async () => {
  const token = await login('weewee');
  const { status, body } = await call('GET', '/entities/tracked?game=wow', { token });
  assert.equal(status, 200);
  assert.equal('metadata' in body, false);
  assert.equal(body.records.length, 7);
  const [never, ...cached] = body.records;
  assert.equal(never.entity.name, 'tarjador');
  assert.deepEqual(Object.keys(never), ['entity', 'views']);
  assert.deepEqual(Object.keys(never.entity), ['type', 'id', 'name', 'region', 'realm', 'blizzardId']);
  assert.deepEqual(Object.keys(cached[0]), ['entity', 'lastCachedAt', 'views']);
  assert.ok(!Number.isNaN(Date.parse(cached[0].lastCachedAt)));
  const ids = cached.map((r) => r.entity.id);
  assert.deepEqual(ids, [...ids].sort((a, b) => a - b));

  const classic = (await call('GET', '/entities/tracked?game=wow_classic', { token })).body.records;
  assert.equal(classic[0].entity.name, 'omero');
  const times = classic.map((r) => Date.parse(r.lastCachedAt));
  assert.deepEqual(times, [...times].sort((a, b) => a - b));
  assert.ok(times[0] < times[times.length - 1]);
});

test('tracked entities count the views of the game that include them', async () => {
  const token = await login('weewee');
  const { records } = (await call('GET', '/entities/tracked?game=wow', { token })).body;
  const views = Object.fromEntries(records.map((r) => [r.entity.name, r.views]));
  assert.equal(views.osbornetank, 2);
  assert.equal(views.tarjador, 1);
  assert.equal(views.jing, 1);
});

test('tracked entities filter by name and paginate with metadata', async () => {
  const token = await login('weewee');
  const filtered = (await call('GET', '/entities/tracked?game=wow&name=RAUX', { token })).body.records;
  assert.deepEqual(filtered.map((r) => r.entity.name), ['rauxiwr', 'rauxeta']);

  const all = (await call('GET', '/entities/tracked?game=wow', { token })).body.records;
  const page = await call('GET', '/entities/tracked?game=wow&page=2&limit=3&include=metadata', { token });
  assert.deepEqual(Object.keys(page.body), ['metadata', 'records']);
  assert.deepEqual(page.body.metadata, { totalCount: 7 });
  assert.deepEqual(page.body.records, all.slice(3, 6));
  const first = await call('GET', '/entities/tracked?game=wow&limit=2', { token });
  assert.deepEqual(first.body.records, all.slice(0, 2));

  const filteredPage = await call('GET', '/entities/tracked?game=wow&name=raux&limit=1&include=metadata', { token });
  assert.equal(filteredPage.body.metadata.totalCount, 2);
  assert.equal(filteredPage.body.records.length, 1);
});

const trackedId = async (token, game, name) =>
  (await call('GET', `/entities/tracked?game=${game}&name=${name}`, { token })).body.records
    .find((r) => r.entity.name === name)?.entity.id;

test('deleting an entity needs delete any entity and validates path params first', async () => {
  const admin = await login('weewee');
  const eric = await login('eric');
  const id = await trackedId(admin, 'wow', 'jing');
  problem(await call('DELETE', `/entities/wow/${id}`, { token: eric }), 403, 'FORBIDDEN');
  const invalid = await call('DELETE', `/entities/WOW/${id}`, { token: eric });
  problem(invalid, 400, 'INVALID_QUERY_PARAMETER');
  assert.equal(invalid.body.detail, 'invalid query param[game]: WOW\nallowed values: [wow, lol, wow_classic, wow_forever]');
  const nan = await call('DELETE', '/entities/wow/abc', { token: eric });
  problem(nan, 404, 'NOT_FOUND');
  assert.equal(nan.body.detail, 'abc');
  const unknown = await call('DELETE', '/entities/wow/99999', { token: admin });
  problem(unknown, 404, 'NOT_FOUND');
  assert.equal(unknown.body.detail, '99999');
  problem(await call('DELETE', `/entities/lol/${id}`, { token: admin }), 404, 'NOT_FOUND');
});

test('entities used by views cannot be deleted', async () => {
  const token = await login('weewee');
  const two = await call('DELETE', `/entities/wow/${await trackedId(token, 'wow', 'osbornetank')}`, { token });
  problem(two, 409, 'ENTITY_IN_USE');
  assert.deepEqual(two.body, { status: 409, code: 'ENTITY_IN_USE', title: 'Entity is used by views', detail: 'used by 2 views' });
  const one = await call('DELETE', `/entities/wow/${await trackedId(token, 'wow', 'jing')}`, { token });
  problem(one, 409, 'ENTITY_IN_USE');
  assert.equal(one.body.detail, 'used by 1 view');
});

test('deleting an unused entity removes it and its cached data', async () => {
  const token = await login('weewee');
  const del = await call('DELETE', '/views/c8HvF3zA', { token });
  await settle(token, del.body.id);
  const tarjador = await trackedId(token, 'wow', 'tarjador');
  const res = await call('DELETE', `/entities/wow/${tarjador}`, { token });
  assert.equal(res.status, 204);
  assert.equal(res.body, undefined);
  assert.equal(await trackedId(token, 'wow', 'tarjador'), undefined);
  const search = await call('GET', '/entities?game=wow&name=tarjador&region=eu&realm=sanguino', { token });
  assert.equal(search.body.data, null);
  assert.equal(search.body.operation.type, 'REQUEST_TO_BE_SYNCED');
  assert.equal(search.body.operation.resourceId, undefined);

  const searched = '/entities?game=wow&name=newchar&region=eu&realm=zuljin';
  await settle(token, (await call('GET', searched, { token })).body.operation.id);
  assert.notEqual((await call('GET', searched, { token })).body.data, null);
  assert.equal((await call('DELETE', `/entities/wow/${await trackedId(token, 'wow', 'newchar')}`, { token })).status, 204);
  const again = await call('GET', searched, { token });
  assert.equal(again.body.data, null);
  assert.equal(again.body.operation.type, 'REQUEST_TO_BE_SYNCED');
  problem(await call('DELETE', `/entities/wow/${tarjador}`, { token }), 404, 'NOT_FOUND');
});

test('exists splits entities into exist, nonExisting and unchecked', async () => {
  const token = await login('service');
  const res = await call('POST', '/entities/exists', {
    token,
    body: {
      game: 'WOW_FOREVER',
      entities: [
        { type: 'wow_forever', name: 'Sanxei', surname: 'Tarde', region: 'eu' },
        { type: 'wow_forever', name: 'notfound', surname: 'x', region: 'eu' },
        { type: 'wow_forever', name: 'unchecked', surname: 'x', region: 'eu' },
      ],
    },
  });
  assert.deepEqual(res.body, {
    exist: [{ name: 'sanxei', surname: 'tarde', region: 'eu' }],
    nonExisting: [{ name: 'notfound', surname: 'x', region: 'eu' }],
    unchecked: [{ name: 'unchecked', surname: 'x', region: 'eu' }],
  });
});

test('classic exists needs each entity\'s mode', async () => {
  const token = await login('service');
  const marielle = { type: 'wow', name: 'Marielle', region: 'eu', realm: 'soulseeker' };
  for (const entity of [marielle, { ...marielle, mode: 'DEFAULT' }]) {
    problem(await call('POST', '/entities/exists', { token, body: { game: 'WOW_CLASSIC', entities: [entity] } }), 400, 'MISSING_MODE');
  }
  problem(await call('POST', '/entities/exists', { token, body: { game: 'WOW_CLASSIC', entities: [{ ...marielle, mode: 'TBC' }] } }), 400, 'BAD_REQUEST');
  problem(await call('POST', '/entities/exists', { token, body: { game: 'WOW_CLASSIC', mode: 'ERA', entities: [marielle] } }), 400, 'BAD_REQUEST');
  const res = await call('POST', '/entities/exists', { token, body: { game: 'WOW_CLASSIC', entities: [{ ...marielle, mode: 'ERA' }] } });
  assert.deepEqual(res.body, { exist: [{ name: 'marielle', region: 'eu', realm: 'soulseeker' }], nonExisting: [], unchecked: [] });
});

test('guild exists follows the per-game rules', async () => {
  const token = await login('service');
  const wow = await call('POST', '/entities/exists/guild', { token, body: { name: 'Method', region: 'eu', realm: 'tarren-mill' } });
  assert.equal(wow.body.guild.type, 'wow');
  const forever = await call('POST', '/entities/exists/guild', { token, body: { name: 'TSALAB', region: 'eu', game: 'WOW_FOREVER' } });
  assert.deepEqual(Object.keys(forever.body.guild), ['type', 'name', 'region', 'blizzardId']);
  assert.equal(forever.body.viewId, TSALAB_VIEW);
  assert.deepEqual((await call('POST', '/entities/exists/guild', { token, body: { name: 'notfound', region: 'eu', realm: 'r' } })).body, { guild: null, viewId: null });
  assert.equal(wow.body.viewId, null);
  problem(await call('POST', '/entities/exists/guild', { token, body: { name: 'x', region: 'eu' } }), 400, 'BAD_REQUEST');
  problem(await call('POST', '/entities/exists/guild', { token, body: { name: 'x', region: 'eu', game: 'LOL' } }), 400, 'BAD_REQUEST');
  const classic = await call('POST', '/entities/exists/guild', {
    token, body: { name: 'Sanxei Guild', region: 'eu', realm: 'nightslayer', game: 'WOW_CLASSIC', mode: 'ANNIVERSARY' },
  });
  assert.deepEqual(Object.keys(classic.body.guild), ['type', 'name', 'realm', 'region', 'blizzardId', 'mode']);
  for (const mode of [undefined, 'DEFAULT', 'TBC']) {
    problem(await call('POST', '/entities/exists/guild', {
      token, body: { name: 'x', region: 'eu', realm: 'r', game: 'WOW_CLASSIC', ...(mode && { mode }) },
    }), 400, 'BAD_REQUEST');
  }
  problem(await call('POST', '/entities/exists/guild', { token, body: { name: 'x', region: 'eu', game: 'WOW_CLASSIC', mode: 'ERA' } }), 400, 'BAD_REQUEST');
  problem(await call('POST', '/entities/exists/guild', { token, body: { name: 'x', region: 'eu', realm: 'r', mode: 'ERA' } }), 400, 'BAD_REQUEST');
  problem(await call('POST', '/entities/exists/guild', { token, body: { name: 'x', region: 'eu', game: 'WOW_FOREVER', mode: 'ERA' } }), 400, 'BAD_REQUEST');
  problem(await call('POST', '/entities/exists/guild', { token, body: { name: 'unavailable', region: 'eu', realm: 'r' } }), 503, 'THIRD_PARTY_UNAVAILABLE');
});

test('group exists answers the guild check under group and needs the game', async () => {
  const token = await login('service');
  const groupExists = (body) => call('POST', '/entities/groups/exists', { token, body });
  const forever = await groupExists({ name: 'TSALAB', region: 'eu', game: 'WOW_FOREVER' });
  assert.equal(forever.status, 200);
  assert.deepEqual(Object.keys(forever.body), ['group', 'viewId']);
  assert.equal(forever.body.group.type, 'wow_forever');
  assert.equal(forever.body.viewId, TSALAB_VIEW);
  const classic = await groupExists({ name: 'Sanxei Guild', region: 'eu', realm: 'nightslayer', game: 'WOW_CLASSIC', mode: 'ERA' });
  assert.equal(classic.body.group.mode, 'ERA');
  assert.deepEqual((await groupExists({ name: 'notfound', region: 'eu', realm: 'r', game: 'WOW' })).body, { group: null, viewId: null });
  problem(await groupExists({ name: 'Method', region: 'eu', realm: 'twisting-nether' }), 400, 'BAD_REQUEST');
  problem(await groupExists({ name: 'x', region: 'eu', realm: 'r', game: 'WOW_CLASSIC' }), 400, 'BAD_REQUEST');
  problem(await groupExists({ name: 'unavailable', region: 'eu', realm: 'r', game: 'WOW' }), 503, 'THIRD_PARTY_UNAVAILABLE');
  assert.equal((await call('POST', '/entities/groups/exists', { body: { name: 'x', region: 'eu', game: 'WOW' } })).status, 401);
});

// --- Tasks -----------------------------------------------------------------------------------

test('tasks run asynchronously and can be listed by type', async () => {
  const token = await login('weewee');
  const res = await call('POST', '/tasks', { token, body: { type: 'CACHE_WOW_DATA_TASK' } });
  assert.equal(res.status, 201);
  assert.equal(res.headers.get('location'), `/tasks/${res.body.id}`);
  assert.equal((await call('GET', `/tasks/${res.body.id}`, { token })).body.taskStatus.status, 'PENDING');
  await sleep(80);
  const task = (await call('GET', `/tasks/${res.body.id}`, { token })).body;
  assert.deepEqual(Object.keys(task), ['id', 'type', 'taskStatus', 'inserted']);
  assert.deepEqual(task.taskStatus, { status: 'SUCCESSFUL' });

  const listed = await call('GET', '/tasks?type=cacheWowDataTask', { token });
  assert.deepEqual(Object.keys(listed.body), ['records']);
  assert.ok(listed.body.records.length >= 2 && listed.body.records.every((t) => t.type === 'CACHE_WOW_DATA_TASK'));
  problem(await call('GET', '/tasks?type=CACHE_WOW_DATA_TASK', { token }), 400, 'INVALID_QUERY_PARAMETER');
  problem(await call('GET', '/tasks/nope', { token }), 404, 'NOT_FOUND');
  problem(await call('POST', '/tasks', { token: await login('eric'), body: { type: 'CACHE_WOW_DATA_TASK' } }), 403, 'FORBIDDEN');
});

test('cacheGameViewDataTask needs a viewId and warns during the cooldown', async () => {
  const token = await login('eric');
  const service = await login('service');
  const noArgs = await call('POST', '/tasks', { token, body: { type: 'CACHE_GAME_VIEW_DATA_TASK' } });
  const recent = await call('POST', '/tasks', {
    token, body: { type: 'CACHE_GAME_VIEW_DATA_TASK', arguments: { viewId: 'm9TjX5uK' } },
  });
  await sleep(80);
  assert.equal((await call('GET', `/tasks/${noArgs.body.id}`, { token: service })).body.taskStatus.status, 'ERROR');
  const status = (await call('GET', `/tasks/${recent.body.id}`, { token: service })).body.taskStatus;
  assert.equal(status.status, 'WARNING');
  assert.ok(status.retryAfter);
});

test('users can only sync the views they own', async () => {
  const sync = { type: 'CACHE_GAME_VIEW_DATA_TASK', arguments: { viewId: 'm9TjX5uK', client: 'eric' } };
  const notOwner = await call('POST', '/tasks', { token: await login('kakoshi'), body: sync });
  assert.equal(notOwner.status, 201);
  await sleep(80);
  const task = (await call('GET', `/tasks/${notOwner.body.id}`, { token: await login('weewee') })).body;
  assert.equal(task.taskStatus.status, 'ERROR');
  assert.equal(task.error.detail, 'kakoshi does not own view m9TjX5uK');
  problem(await call('POST', '/tasks', { token: await login('eric'), body: { type: 'CACHE_CLEAR_TASK' } }), 403, 'FORBIDDEN');
  problem(await call('POST', '/tasks', { token: await login('service'), body: sync }), 403, 'FORBIDDEN');

  const admin = await login('weewee');
  const { viewId } = sync.arguments;
  const byAdmin = await call('POST', '/tasks', { token: admin, body: { ...sync, arguments: { viewId } } });
  await sleep(80);
  assert.equal((await call('GET', `/tasks/${byAdmin.body.id}`, { token: admin })).body.taskStatus.status, 'WARNING');
});

test('task errors are only shown to callers with get task errors', async () => {
  const admin = await login('weewee');
  const service = await login('service');
  const seeded = (await call('GET', '/tasks?type=updateWowForeverGuilds', { token: admin })).body.records[0];
  assert.deepEqual(Object.keys(seeded), ['id', 'type', 'taskStatus', 'inserted', 'error']);
  assert.equal(seeded.error.arguments, null);
  assert.match(seeded.error.detail, /^java\.lang\.IllegalStateException: .*\n\tat /);

  const noArgs = await call('POST', '/tasks', { token: admin, body: { type: 'CACHE_GAME_VIEW_DATA_TASK' } });
  const badView = await call('POST', '/tasks', {
    token: admin, body: { type: 'CACHE_GAME_VIEW_DATA_TASK', arguments: { viewId: 'nope' } },
  });
  const ok = await call('POST', '/tasks', { token: admin, body: { type: 'CACHE_WOW_DATA_TASK' } });
  await sleep(80);
  assert.deepEqual((await call('GET', `/tasks/${noArgs.body.id}`, { token: admin })).body.error,
    { arguments: null, detail: 'viewId argument is required' });
  assert.deepEqual((await call('GET', `/tasks/${badView.body.id}`, { token: admin })).body.error,
    { arguments: { viewId: 'nope' }, detail: 'view nope not found' });
  assert.ok(!('error' in (await call('GET', `/tasks/${ok.body.id}`, { token: admin })).body));

  const adminList = (await call('GET', '/tasks', { token: admin })).body.records;
  const failed = (t) => ['ERROR', 'WARNING'].includes(t.taskStatus.status);
  assert.ok(adminList.some((t) => t.taskStatus.status === 'WARNING'));
  assert.ok(adminList.filter((t) => !failed(t)).every((t) => !('error' in t)));
  assert.ok(adminList.filter(failed).every((t) => t.error));

  const serviceList = (await call('GET', '/tasks', { token: service })).body.records;
  assert.equal(serviceList.length, adminList.length);
  assert.ok(serviceList.every((t) => !('error' in t)));
  for (const id of [seeded.id, noArgs.body.id, badView.body.id]) {
    const task = (await call('GET', `/tasks/${id}`, { token: service })).body;
    assert.equal(task.taskStatus.status, 'ERROR');
    assert.deepEqual(Object.keys(task), ['id', 'type', 'taskStatus', 'inserted']);
  }
});

test('tasks are listed newest first with status filter, paging and metadata', async () => {
  const token = await login('weewee');
  const types = (res) => res.body.records.map((t) => t.type);
  assert.deepEqual(types(await call('GET', '/tasks', { token })), [
    'TOKEN_CLEANUP_TASK', 'CACHE_WOW_CLASSIC_DATA_TASK', 'UPDATE_WOW_FOREVER_GUILDS', 'CACHE_LOL_DATA_TASK', 'CACHE_WOW_DATA_TASK',
  ]);

  assert.deepEqual(types(await call('GET', '/tasks?status=error', { token })), ['UPDATE_WOW_FOREVER_GUILDS']);
  assert.deepEqual(types(await call('GET', '/tasks?status=error,warning', { token })),
    ['CACHE_WOW_CLASSIC_DATA_TASK', 'UPDATE_WOW_FOREVER_GUILDS']);
  assert.deepEqual(types(await call('GET', '/tasks?status=successful&type=cacheLolDataTask', { token })), ['CACHE_LOL_DATA_TASK']);
  for (const status of ['ERROR', 'error,', '', 'error,nope']) {
    const invalid = await call('GET', `/tasks?status=${status}`, { token: await login('eric') });
    problem(invalid, 400, 'INVALID_QUERY_PARAMETER');
    assert.equal(invalid.body.detail, `invalid query param[status]: ${status}\nallowed values: [pending, successful, error, warning]`);
  }

  const page = await call('GET', '/tasks?page=2&limit=2&include=metadata', { token });
  assert.deepEqual(Object.keys(page.body), ['metadata', 'records']);
  assert.deepEqual(page.body.metadata, { totalCount: 5 });
  assert.deepEqual(types(page), ['UPDATE_WOW_FOREVER_GUILDS', 'CACHE_LOL_DATA_TASK']);
  const filtered = await call('GET', '/tasks?status=successful&limit=1&include=metadata', { token });
  assert.deepEqual(filtered.body.metadata, { totalCount: 3 });
  assert.deepEqual(types(filtered), ['TOKEN_CLEANUP_TASK']);
  problem(await call('GET', '/tasks?limit=0', { token }), 400, 'INVALID_QUERY_PARAMETER');
  problem(await call('GET', '/tasks?page=x&limit=1', { token }), 400, 'INVALID_QUERY_PARAMETER');

  const sameTime = new Date();
  for (const t of store.app.locals.store.tasks.values()) t.inserted = sameTime;
  const tied = (await call('GET', '/tasks', { token })).body.records.map((t) => t.id);
  assert.deepEqual(tied, [...tied].sort());
});

// --- Credentials, roles, activities, subscriptions, sources ---------------------------------

test('changing a password or deleting a user closes their sessions', async () => {
  const token = await login('weewee');
  const session = async (basic) => (await call('POST', '/auth', { basic })).body.refreshToken;
  const refreshStatus = async (refreshToken) => (await call('POST', '/auth/refresh', { token: refreshToken })).status;

  const first = await session('eric:1234');
  assert.equal((await call('PATCH', '/credentials/eric', { token, body: { roles: ['USER'] } })).status, 204);
  assert.equal(await refreshStatus(first), 200);
  assert.equal((await call('PATCH', '/credentials/eric', { token, body: { password: 'new-password1' } })).status, 204);
  assert.equal(await refreshStatus(first), 401);

  const second = await session('eric:new-password1');
  assert.equal((await call('DELETE', '/credentials/eric', { token })).status, 204);
  assert.equal(await refreshStatus(second), 401);
});

test('deleting a user deletes the views only they own and leaves the shared ones', async () => {
  const token = await login('weewee');
  const views = store.app.locals.store.views;
  const [own, shared] = [...views.values()];
  own.owners = ['eric'];
  shared.owners = ['weewee', 'eric'];
  assert.equal((await call('DELETE', '/credentials/eric', { token })).status, 204);
  assert.equal(views.has(own.id), false);
  assert.deepEqual(views.get(shared.id).owners, ['weewee']);
});

test('a view still pending when its owner is deleted is not created', async () => {
  const token = await login('weewee');
  const eric = await login('eric');
  const created = await call('POST', '/views', { token: eric, body: guildView() });
  assert.equal((await call('DELETE', '/credentials/eric', { token })).status, 204);
  assert.equal((await settle(eric, created.body.id)).status, 'FAILED');
  assert.equal(store.app.locals.store.views.has(created.body.resourceId), false);
});

test('new passwords follow the rules of the backend', async () => {
  const token = await login('weewee');
  const roles = ['USER'];
  for (const password of ['short1', 'abcdefgh', '12345678', 'ABCDEFGHIJKLMN', 'ñ'.repeat(37)]) {
    problem(await call('POST', '/credentials', { token, body: { userName: 'new', password, roles } }), 400, 'INVALID_PASSWORD');
    problem(await call('PUT', '/credentials/eric', { token, body: { password, roles } }), 400, 'INVALID_PASSWORD');
    problem(await call('PATCH', '/credentials/eric', { token, body: { password } }), 400, 'INVALID_PASSWORD');
  }
  problem(await call('PATCH', '/credentials/eric', { token, body: { password: 'Password1' } }), 400, 'COMMON_PASSWORD');
  assert.equal((await call('PATCH', '/credentials/eric', { token, body: { password: 'ABCDEFGHIJKLMNO' } })).status, 204);
});

test('user names follow the rules of the backend and ignore their case', async () => {
  const token = await login('weewee');
  const create = (userName) => call('POST', '/credentials', { token, body: { userName, password: 'new-password1', roles: ['USER'] } });
  for (const userName of ['', '-new', 'new-', 'ne--w', 'ne_w', 'ne:w', 'a'.repeat(40)]) {
    problem(await create(userName), 400, 'INVALID_USER_NAME');
  }
  problem(await create('ERIC'), 409, 'USER_ALREADY_EXISTS');
  assert.equal((await call('POST', '/auth', { basic: 'ERIC:1234' })).status, 200);
  assert.equal((await call('GET', '/credentials/ERIC', { token })).body.userName, 'eric');
});

test('a registration is requested with an email and the service token', async () => {
  const token = await login('service');
  const request = (email, as = token) => call('POST', '/registrations', { token: as, body: { email } });
  const { registrations } = store.app.locals.store;

  assert.equal((await request(' SanXei@Kos.gg ')).status, 202);
  assert.equal((await request('sanxei@kos.gg')).status, 202);
  assert.deepEqual([...registrations.values()].map((r) => r.email), ['sanxei@kos.gg']);

  for (const email of ['', 'sanxei', 'sanxei@kos', 'a@kos.gg,b@kos.gg', 'san xei@kos.gg']) {
    problem(await request(email), 400, 'INVALID_EMAIL');
  }
  problem(await request('eric@kos.gg', await login('eric')), 403, 'FORBIDDEN');
  assert.equal((await call('POST', '/registrations', { body: { email: 'eric@kos.gg' } })).status, 401);

  for (let i = registrations.size; i < 100; i++) assert.equal((await request(`user${i}@kos.gg`)).status, 202);
  problem(await request('eric@kos.gg'), 503, 'TOO_MANY_REGISTRATIONS');
});

test('an admin lists, approves and rejects registrations, several at once', async () => {
  const service = await login('service');
  const token = await login('weewee');
  for (const email of ['a@kos.gg', 'b@kos.gg', 'c@kos.gg']) await call('POST', '/registrations', { token: service, body: { email } });
  const list = async () => (await call('GET', '/registrations', { token })).body;
  const [a, b, c] = await list();
  assert.deepEqual([a.email, b.email, c.email], ['a@kos.gg', 'b@kos.gg', 'c@kos.gg']);
  assert.equal(a.linkExpiresAt, null);

  const approved = await call('POST', '/registrations/approvals', { token, body: { ids: [a.id, b.id, 'ghost'] } });
  assert.equal(approved.status, 202);
  assert.deepEqual(approved.body.map((o) => o.type), ['REGISTRATION_APPROVED', 'REGISTRATION_APPROVED']);
  for (const { id } of approved.body) assert.equal((await settle(token, id)).status, 'COMPLETED');
  const { sentLinks } = store.app.locals.store;
  assert.deepEqual([...sentLinks.keys()], ['a@kos.gg', 'b@kos.gg']);
  assert.notEqual(sentLinks.get('a@kos.gg'), sentLinks.get('b@kos.gg'));
  assert.ok((await list())[0].linkExpiresAt);

  assert.equal((await call('POST', '/registrations/rejections', { token, body: { ids: [b.id, c.id] } })).status, 204);
  assert.deepEqual((await list()).map((r) => r.id), [a.id]);

  problem(await call('GET', '/registrations', { token: service }), 403, 'FORBIDDEN');
  problem(await call('POST', '/registrations/approvals', { token: service, body: { ids: [a.id] } }), 403, 'FORBIDDEN');
  problem(await call('POST', '/registrations/rejections', { token: service, body: { ids: [a.id] } }), 403, 'FORBIDDEN');
});

test('an approved registration is completed once with its link', async () => {
  const service = await login('service');
  const token = await login('weewee');
  await call('POST', '/registrations', { token: service, body: { email: 'new@kos.gg' } });
  const [{ id }] = (await call('GET', '/registrations', { token })).body;
  const [operation] = (await call('POST', '/registrations/approvals', { token, body: { ids: [id] } })).body;
  await settle(token, operation.id);
  const linkToken = store.app.locals.store.sentLinks.get('new@kos.gg');
  const complete = (body = {}, as = service) => call('POST', '/registrations/completion', {
    token: as, body: { token: linkToken, userName: 'New', password: 'new-password1', ...body },
  });

  problem(await complete({}, token), 403, 'FORBIDDEN');
  problem(await complete({ token: 'unknown' }), 404, 'REGISTRATION_LINK_NOT_VALID');
  problem(await complete({ userName: 'eric' }), 409, 'USER_ALREADY_EXISTS');
  problem(await complete({ userName: 'ne:w' }), 400, 'INVALID_USER_NAME');
  problem(await complete({ password: 'short' }), 400, 'INVALID_PASSWORD');
  assert.equal((await complete()).status, 201);
  problem(await complete({ userName: 'other' }), 404, 'REGISTRATION_LINK_NOT_VALID');
  assert.equal((await call('POST', '/auth', { basic: 'new:new-password1' })).status, 200);
  assert.deepEqual((await call('GET', '/credentials/new', { token })).body, { userName: 'new', roles: ['USER'], email: 'new@kos.gg' });

  assert.equal((await call('POST', '/registrations', { token: service, body: { email: 'new@kos.gg' } })).status, 202);
  assert.deepEqual((await call('GET', '/registrations', { token })).body, []);
});

test('a password reset is requested with the email of an account, answering the same to any', async () => {
  const service = await login('service');
  const request = (email, as = service) => call('POST', '/credentials/password-reset', { token: as, body: { email } });
  const { passwordResets } = store.app.locals.store;

  assert.equal((await request('nobody@kos.gg')).status, 202);
  assert.equal(passwordResets.size, 0);
  const requested = await request(' Eric@Example.com ');
  assert.equal(requested.status, 202);
  assert.equal(requested.body, undefined);
  const { id } = passwordResets.get('eric');
  await request('eric@example.com');
  assert.equal(passwordResets.get('eric').id, id);

  const [operation] = [...store.app.locals.store.operations.values()].filter((o) => o.aggregateRoot === `/password-resets/${id}`);
  assert.equal((await settle(service, operation.id)).status, 'COMPLETED');
  assert.ok(store.app.locals.store.sentLinks.get('eric@example.com'));

  problem(await request('eric@example.com', await login('eric')), 403, 'FORBIDDEN');
  assert.equal((await call('POST', '/credentials/password-reset', { body: { email: 'eric@example.com' } })).status, 401);
});

test('a password is reset once with the link of the email', async () => {
  const service = await login('service');
  await call('POST', '/credentials/password-reset', { token: service, body: { email: 'eric@example.com' } });
  const { passwordResets, sentLinks, operations } = store.app.locals.store;
  const { id } = passwordResets.get('eric');
  await settle(service, [...operations.values()].find((o) => o.aggregateRoot === `/password-resets/${id}`).id);
  const complete = (body = {}, as = service) => call('POST', '/credentials/password-reset/completion', {
    token: as, body: { token: sentLinks.get('eric@example.com'), password: 'new-password1', ...body },
  });
  const { refreshToken } = (await call('POST', '/auth', { basic: 'eric:1234' })).body;

  problem(await complete({}, await login('eric')), 403, 'FORBIDDEN');
  problem(await complete({ token: 'unknown' }), 404, 'PASSWORD_RESET_LINK_NOT_VALID');
  problem(await complete({ password: 'short' }), 400, 'INVALID_PASSWORD');
  assert.equal((await complete()).status, 204);
  problem(await complete(), 404, 'PASSWORD_RESET_LINK_NOT_VALID');
  assert.equal((await call('POST', '/auth/refresh', { token: refreshToken })).status, 401);
  assert.equal((await call('POST', '/auth', { basic: 'eric:1234' })).status, 401);
  assert.equal((await call('POST', '/auth', { basic: 'eric:new-password1' })).status, 200);
});

test('changing a password stops the link of a pending password reset', async () => {
  const service = await login('service');
  await call('POST', '/credentials/password-reset', { token: service, body: { email: 'eric@example.com' } });
  const { passwordResets, sentLinks, operations } = store.app.locals.store;
  const { id } = passwordResets.get('eric');
  await settle(service, [...operations.values()].find((o) => o.aggregateRoot === `/password-resets/${id}`).id);

  await call('POST', '/credentials/password-change', {
    token: await login('eric'), body: { currentPassword: '1234', newPassword: 'new-password1' },
  });

  problem(await call('POST', '/credentials/password-reset/completion', {
    token: service, body: { token: sentLinks.get('eric@example.com'), password: 'other-password1' },
  }), 404, 'PASSWORD_RESET_LINK_NOT_VALID');
});

test('people change their own password with the current one, which closes their sessions', async () => {
  const { accessToken, refreshToken } = (await call('POST', '/auth', { basic: 'eric:1234' })).body;
  const change = (currentPassword, newPassword, token = accessToken) =>
    call('POST', '/credentials/password-change', { token, body: { currentPassword, newPassword } });

  problem(await change('wrong', 'new-password1'), 400, 'WRONG_PASSWORD');
  problem(await change('1234', 'short'), 400, 'INVALID_PASSWORD');
  problem(await change('1234', 'new-password1', await login('service')), 403, 'FORBIDDEN');
  assert.equal((await call('POST', '/auth/refresh', { token: refreshToken })).status, 200);
  assert.equal((await change('1234', 'new-password1')).status, 204);
  assert.equal((await call('POST', '/auth/refresh', { token: refreshToken })).status, 401);
  assert.equal((await call('POST', '/auth', { basic: 'eric:1234' })).status, 401);
  assert.equal((await call('POST', '/auth', { basic: 'eric:new-password1' })).status, 200);
});

test('credentials CRUD', async () => {
  const token = await login('weewee');
  assert.equal((await call('POST', '/credentials', { token, body: { userName: 'new', password: 'pw-password1', roles: ['USER'] } })).status, 201);
  problem(await call('POST', '/credentials', { token, body: { userName: 'new', password: 'pw-password1', roles: ['USER'] } }), 409, 'USER_ALREADY_EXISTS');
  assert.deepEqual((await call('GET', '/credentials/new', { token })).body, { userName: 'new', roles: ['USER'], email: null });
  assert.equal((await call('PATCH', '/credentials/new', { token, body: { roles: ['ADMIN'] } })).status, 204);
  assert.equal((await call('PUT', '/credentials/new', { token, body: { password: 'x-password1', roles: ['USER'] } })).status, 204);
  assert.equal((await call('POST', '/auth', { basic: 'new:x-password1' })).status, 200);
  problem(await call('DELETE', '/credentials/weewee', { token }), 400, 'CANT_DELETE_YOURSELF');
  assert.equal((await call('DELETE', '/credentials/new', { token })).status, 204);
  problem(await call('GET', '/credentials/new', { token }), 404, 'NOT_FOUND');

  const eric = await login('eric');
  assert.deepEqual((await call('GET', '/credentials/eric', { token: eric })).body, { userName: 'eric', roles: ['USER'], email: 'eric@example.com' });
  assert.ok((await call('GET', '/credentials', { token })).body.every((c) => !('email' in c)));
  problem(await call('GET', '/credentials/kakoshi', { token: eric }), 403, 'FORBIDDEN');
});

test('service account tokens are created by admins for service accounts only', async () => {
  assert.equal((await call('POST', '/credentials/service/tokens')).status, 401);
  problem(await call('POST', '/credentials/service/tokens', { token: await login('eric') }), 403, 'FORBIDDEN');
  const token = await login('weewee');
  const missing = await call('POST', '/credentials/nobody/tokens', { token });
  problem(missing, 404, 'NOT_FOUND');
  assert.equal(missing.body.detail, 'nobody');
  const notService = await call('POST', '/credentials/eric/tokens', { token });
  problem(notService, 400, 'NOT_A_SERVICE_ACCOUNT');
  assert.deepEqual(notService.body, { status: 400, code: 'NOT_A_SERVICE_ACCOUNT', title: 'Not a service account', detail: 'eric' });

  const res = await call('POST', '/credentials/service/tokens', { token });
  assert.equal(res.status, 201);
  assert.deepEqual(Object.keys(res.body), ['token']);
  const claims = jwt.verify(res.body.token, config.jwtSecret);
  assert.equal(claims.username, 'service');
  assert.equal(claims.mode, 'access');
  assert.equal(claims.exp, undefined);
  assert.equal((await call('GET', '/sources/wow/static', { token: res.body.token })).status, 200);
});

test('service accounts have no password and every other account has one', async () => {
  const token = await login('weewee');
  const withPassword = { status: 400, code: 'SERVICE_ACCOUNT_WITH_PASSWORD', title: "Service accounts can't have a password" };
  const required = { status: 400, code: 'PASSWORD_REQUIRED', title: 'Password required' };
  const expect = async (res, body) => {
    problem(res, body.status, body.code);
    assert.deepEqual(res.body, body);
  };

  await expect(await call('POST', '/credentials', { token, body: { userName: 'bot', password: 'pw-password1', roles: ['SERVICE'] } }), withPassword);
  await expect(await call('POST', '/credentials', { token, body: { userName: 'human', roles: ['USER'] } }), required);
  await expect(await call('POST', '/credentials', { token, body: { userName: 'eric', roles: ['USER'] } }), required);
  problem(await call('POST', '/credentials', { token: await login('eric'), body: { userName: 'bot', password: 'pw-password1', roles: ['SERVICE'] } }), 403, 'FORBIDDEN');
  assert.equal((await call('POST', '/credentials', { token, body: { userName: 'bot', roles: ['SERVICE'] } })).status, 201);
  assert.equal((await call('POST', '/credentials', { token, body: { userName: 'human', password: 'pw-password1', roles: ['USER'] } })).status, 201);
  assert.deepEqual((await call('GET', '/credentials/bot', { token })).body, { userName: 'bot', roles: ['SERVICE'], email: null });
  assert.equal((await call('POST', '/credentials/bot/tokens', { token })).status, 201);

  await expect(await call('PUT', '/credentials/bot', { token, body: { password: 'pw-password1', roles: ['SERVICE'] } }), withPassword);
  await expect(await call('PUT', '/credentials/bot', { token, body: { roles: ['USER'] } }), required);
  assert.equal((await call('PUT', '/credentials/bot', { token, body: { password: 'pw-password1', roles: ['USER'] } })).status, 204);
  assert.equal((await call('POST', '/auth', { basic: 'bot:pw-password1' })).status, 200);
  assert.equal((await call('PUT', '/credentials/bot', { token, body: { roles: ['SERVICE'] } })).status, 204);
  assert.equal((await call('POST', '/auth', { basic: 'bot:pw-password1' })).status, 401);

  await expect(await call('PATCH', '/credentials/bot', { token, body: { password: 'pw-password1' } }), withPassword);
  await expect(await call('PATCH', '/credentials/bot', { token, body: { roles: ['USER'] } }), required);
  await expect(await call('PATCH', '/credentials/human', { token, body: { password: 'pw-password1', roles: ['SERVICE'] } }), withPassword);
  assert.equal((await call('PATCH', '/credentials/bot', { token, body: { roles: ['USER'], password: 'new-password1' } })).status, 204);
  assert.equal((await call('POST', '/auth', { basic: 'bot:new-password1' })).status, 200);
  assert.equal((await call('PATCH', '/credentials/bot', { token, body: { roles: ['ADMIN'] } })).status, 204);
  assert.equal((await call('POST', '/auth', { basic: 'bot:new-password1' })).status, 200);

  assert.equal((await call('PATCH', '/credentials/human', { token, body: { roles: ['SERVICE'] } })).status, 204);
  assert.equal((await call('POST', '/auth', { basic: 'human:pw-password1' })).status, 401);
  await expect(await call('PATCH', '/credentials/human', { token, body: { roles: ['USER'] } }), required);
  assert.equal((await call('PATCH', '/credentials/human', { token, body: {} })).status, 204);

  await expect(await call('PATCH', '/credentials/nobody', { token, body: {} }), required);
  assert.equal((await call('PATCH', '/credentials/nobody', { token, body: { password: 'pw-password1' } })).status, 204);
  assert.equal((await call('GET', '/credentials/nobody', { token })).status, 404);
});

test('roles and activities', async () => {
  const token = await login('weewee');
  assert.deepEqual((await call('GET', '/roles', { token })).body, ['ADMIN', 'USER', 'SERVICE']);
  const user = (await call('GET', '/roles/user', { token })).body;
  assert.equal(user.first, 'USER');
  assert.ok(user.second.includes('get operation status'));
  assert.equal((await call('GET', '/roles/nope', { token })).status, 500);
  assert.equal((await call('PUT', '/roles/user', { token, body: { activities: ['login'] } })).status, 204);
  assert.deepEqual((await call('GET', '/roles/user', { token })).body.second, ['login']);
  assert.ok((await call('GET', '/activities', { token })).body.includes('get any operation status'));
});

test('subscriptions and static data', async () => {
  const token = await login('weewee');
  const subs = (await call('GET', '/subscriptions', { token })).body;
  assert.deepEqual(Object.keys(subs), ['views', 'sync-lol', 'sync-wow', 'sync-wow-classic', 'entities', 'sync-wow-forever', 'registrations', 'password-resets']);
  assert.deepEqual(subs.views, {
    status: 'WAITING', version: 1258, time: subs.views.time, lastError: null, pendingEvents: 0, nextEvent: null,
  });
  const season = (await call('GET', '/sources/wow/static', { token })).body;
  assert.ok(season.dungeons.length > 0);
  problem(await call('GET', '/subscriptions', { token: await login('eric') }), 403, 'FORBIDDEN');
});

test('subscriptions show their pending events and, only when FAILED, the last error', async () => {
  const subs = (await call('GET', '/subscriptions', { token: await login('weewee') })).body;
  assert.deepEqual(Object.fromEntries(Object.entries(subs).map(([name, s]) => [name, s.status])), {
    views: 'WAITING', 'sync-lol': 'WAITING', 'sync-wow': 'FAILED', 'sync-wow-classic': 'WAITING', entities: 'WAITING',
    'sync-wow-forever': 'RUNNING',
    registrations: 'WAITING',
    'password-resets': 'WAITING',
  });
  const failed = subs['sync-wow'];
  assert.equal(failed.lastError, 'Read timed out');
  assert.equal(failed.pendingEvents, 1);
  assert.deepEqual(failed.nextEvent, {
    version: 1258, operationId: 'a9b8c7d6-4e5f-4a1b-8c2d-3e4f5a6b7c8d', aggregateRoot: '/entity/-1',
    eventType: 'requestToBeSynced', timestamp: failed.nextEvent.timestamp,
  });
  assert.equal(new Date(failed.nextEvent.timestamp).toISOString(), failed.nextEvent.timestamp);
  assert.equal(subs['sync-wow-forever'].pendingEvents, 3);
  assert.equal(subs['sync-wow-forever'].nextEvent.version, 1256);
  assert.equal(subs['sync-wow-forever'].lastError, null);
});

test('new events are processed by WAITING subscriptions and pile up on stopped ones', async () => {
  const token = await login('weewee');
  await settle(token, (await call('POST', '/views', { token, body: wowView() })).body.id);
  const subs = (await call('GET', '/subscriptions', { token })).body;
  assert.equal(subs.views.pendingEvents, 0);
  assert.equal(subs['sync-wow'].version, 1257);
  assert.equal(subs['sync-wow'].pendingEvents, 4);
  assert.equal(subs['sync-wow'].nextEvent.version, 1258);
});

test('retrying and skipping need manage event subscriptions', async () => {
  for (const action of ['retry', 'skip']) {
    assert.equal((await call('POST', `/subscriptions/sync-wow/${action}`, { body: { version: 1258 } })).status, 401);
    problem(await call('POST', `/subscriptions/sync-wow/${action}`, { token: await login('eric'), body: { version: 1258 } }),
      403, 'FORBIDDEN');
  }
});

test('retry moves a FAILED subscription on and clears its error', async () => {
  const token = await login('weewee');
  const res = await call('POST', '/subscriptions/sync-wow/retry', { token });
  assert.equal(res.status, 204);
  assert.equal(res.body, undefined);
  const sub = (await call('GET', '/subscriptions', { token })).body['sync-wow'];
  assert.deepEqual([sub.status, sub.lastError, sub.pendingEvents, sub.nextEvent], ['WAITING', null, 0, null]);
  problem(await call('POST', '/subscriptions/sync-wow/retry', { token }), 409, 'SUBSCRIPTION_NOT_FAILED');
});

test('retry answers 404 for unknown subscriptions and 409 when not FAILED', async () => {
  const token = await login('weewee');
  const missing = await call('POST', '/subscriptions/nope/retry', { token });
  problem(missing, 404, 'NOT_FOUND');
  assert.equal(missing.body.detail, 'nope');
  const running = await call('POST', '/subscriptions/sync-wow-forever/retry', { token });
  problem(running, 409, 'SUBSCRIPTION_NOT_FAILED');
  assert.deepEqual(running.body, { status: 409, code: 'SUBSCRIPTION_NOT_FAILED', title: 'Subscription is not failed', detail: 'sync-wow-forever' });
});

test('skip fails the operation of the failed event without listing it as skipped and moves the subscription on', async () => {
  const token = await login('weewee');
  assert.equal((await call('POST', '/subscriptions/sync-wow/skip', { token, body: { version: 1258 } })).status, 204);

  const sub = (await call('GET', '/subscriptions', { token })).body['sync-wow'];
  assert.deepEqual([sub.status, sub.lastError, sub.pendingEvents], ['WAITING', null, 0]);
  assert.ok(sub.version > 1258);

  const reason = 'Skipped manually by weewee: Read timed out';
  assert.ok((await call('GET', '/skipped-events', { token })).body.every((e) => e.version !== 1258));
  assert.deepEqual((await call('GET', '/operations/a9b8c7d6-4e5f-4a1b-8c2d-3e4f5a6b7c8d', { token })).body,
    { id: 'a9b8c7d6-4e5f-4a1b-8c2d-3e4f5a6b7c8d', status: 'FAILED', error: reason });
  const events = (await call('GET', '/operations/a9b8c7d6-4e5f-4a1b-8c2d-3e4f5a6b7c8d/events', { token })).body;
  assert.deepEqual(events.map((e) => [e.eventType, e.causedBy]), [['requestToBeSynced', null], ['operationFailed', 1258]]);

  problem(await call('POST', '/subscriptions/sync-wow/skip', { token, body: { version: 1258 } }), 409, 'SUBSCRIPTION_NOT_FAILED');
});

test('skip checks the body, the subscription and the event it is stopped at', async () => {
  const token = await login('weewee');
  problem(await call('POST', '/subscriptions/sync-wow/skip', { token, body: {} }), 400, 'BAD_REQUEST');
  problem(await call('POST', '/subscriptions/sync-wow/skip', { token, body: { version: '1258' } }), 400, 'BAD_REQUEST');
  const missing = await call('POST', '/subscriptions/nope/skip', { token, body: { version: 1258 } });
  problem(missing, 404, 'NOT_FOUND');
  assert.equal(missing.body.detail, 'nope');
  problem(await call('POST', '/subscriptions/views/skip', { token, body: { version: 1258 } }), 409, 'SUBSCRIPTION_NOT_FAILED');
  const mismatch = await call('POST', '/subscriptions/sync-wow/skip', { token, body: { version: 1257 } });
  problem(mismatch, 409, 'SUBSCRIPTION_EVENT_MISMATCH');
  assert.deepEqual(mismatch.body, {
    status: 409, code: 'SUBSCRIPTION_EVENT_MISMATCH', title: 'The subscription is not stopped at that event', detail: 'sync-wow',
  });
  assert.equal((await call('GET', '/subscriptions', { token })).body['sync-wow'].status, 'FAILED');
});

test('skipped events need get skipped events and are listed newest first', async () => {
  assert.equal((await call('GET', '/skipped-events')).status, 401);
  assert.equal((await call('GET', '/skipped-events', { token: 'garbage' })).status, 401);
  problem(await call('GET', '/skipped-events', { token: await login('eric') }), 403, 'FORBIDDEN');
  problem(await call('GET', '/skipped-events', { token: await login('service') }), 403, 'FORBIDDEN');

  const res = await call('GET', '/skipped-events', { token: await login('weewee') });
  assert.equal(res.status, 200);
  assert.equal(res.body.length, 2);
  for (const e of res.body) {
    assert.deepEqual(Object.keys(e), ['version', 'operationId', 'aggregateRoot', 'owner', 'eventType', 'data', 'reason', 'skippedAt']);
    assert.equal(typeof e.data, 'string');
    assert.equal(typeof JSON.parse(e.data).type, 'string');
    assert.ok(e.reason);
    assert.equal(new Date(e.skippedAt).toISOString(), e.skippedAt);
  }
  assert.ok(res.body[0].version > res.body[1].version);
  assert.deepEqual(res.body.map((e) => [e.eventType, e.aggregateRoot, e.owner]),
    [['viewToBeCreated', '/views/5b7e2c1d-4a3f-4e6b-8d9c-2f1a0e3b4c5d', 'eric'], ['requestToBeSynced', '/entity/3', 'service']]);
});

test('the operation of a skipped event is FAILED with no error', async () => {
  const [viewEvent, entityEvent] = (await call('GET', '/skipped-events', { token: await login('weewee') })).body;
  const eric = await login('eric');
  assert.deepEqual((await call('GET', `/operations/${viewEvent.operationId}`, { token: eric })).body,
    { id: viewEvent.operationId, status: 'FAILED' });
  assert.deepEqual((await call('GET', `/operations/${entityEvent.operationId}`, { token: await login('weewee') })).body,
    { id: entityEvent.operationId, status: 'FAILED' });
});

const FOLLOWED_VIEW = 'aB3xK9pQ'; // kakoshi's, followed by eric in the seed
const UNPUBLISHED_VIEW = 'c8HvF3zA'; // eric's
const followedIds = async (token, query = '') =>
  (await call('GET', `/views?followed=true${query}`, { token })).body.records.map((v) => v.id);

test('following a view lists it among the followed ones until it is unfollowed', async () => {
  const eric = await login('eric');
  assert.deepEqual(await followedIds(eric), [FOLLOWED_VIEW]);

  for (let i = 0; i < 2; i++) {
    const res = await call('PUT', '/views/lol-view/follow', { token: eric });
    assert.equal(res.status, 204);
    assert.equal(res.body, undefined);
  }
  assert.deepEqual((await followedIds(eric)).sort(), [FOLLOWED_VIEW, 'lol-view']);
  assert.deepEqual(await followedIds(eric, '&game=wow'), []);
  const page = (await call('GET', '/views?followed=true&limit=1&page=2&include=metadata', { token: eric })).body;
  assert.equal(page.metadata.totalCount, 2);
  assert.equal(page.records.length, 1);
  assert.equal(page.records[0].followers, undefined);
  const own = (await call('GET', '/views', { token: eric })).body.records;
  assert.ok(own.every((v) => v.owners.includes('eric')));

  assert.equal((await call('DELETE', '/views/lol-view/follow', { token: eric })).status, 204);
  problem(await call('DELETE', '/views/lol-view/follow', { token: eric }), 404, 'VIEW_NOT_FOLLOWED');
  problem(await call('DELETE', '/views/unknown/follow', { token: eric }), 404, 'VIEW_NOT_FOLLOWED');
  assert.deepEqual(await followedIds(eric), [FOLLOWED_VIEW]);
  assert.deepEqual(await followedIds(await login('weewee')), []);
});

test('only published views of someone else that are not of a guild can be followed', async () => {
  const eric = await login('eric');
  const kakoshi = await login('kakoshi');
  problem(await call('PUT', '/views/unknown/follow', { token: eric }), 404, 'NOT_FOUND');
  problem(await call('PUT', `/views/${TSALAB_VIEW}/follow`, { token: eric }), 400, 'GUILD_VIEW_NOT_FOLLOWABLE');
  problem(await call('PUT', `/views/${UNPUBLISHED_VIEW}/follow`, { token: kakoshi }), 400, 'VIEW_NOT_PUBLISHED');
  problem(await call('PUT', '/views/wow-classic-view/follow', { token: eric }), 409, 'ALREADY_VIEW_OWNER');
  const service = await login('service');
  problem(await call('PUT', '/views/lol-view/follow', { token: service }), 403, 'FORBIDDEN');
  problem(await call('DELETE', '/views/lol-view/follow', { token: service }), 403, 'FORBIDDEN');
  problem(await call('GET', '/views?followed=true', { token: service }), 403, 'FORBIDDEN');
});

test('a user follows 10 views of a game at most', async () => {
  const eric = await login('eric'); // already follows one LOL view
  const weewee = await login('weewee');
  const lolView = { name: 'Followed', published: true, featured: false, game: 'LOL', entities: [] };
  const ids = [];
  for (let i = 0; i < 10; i++) {
    const { body } = await call('POST', '/views', { token: weewee, body: lolView });
    await settle(weewee, body.id);
    ids.push(body.resourceId);
  }
  for (const id of ids.slice(0, 9)) assert.equal((await call('PUT', `/views/${id}/follow`, { token: eric })).status, 204);
  problem(await call('PUT', `/views/${ids[9]}/follow`, { token: eric }), 400, 'TOO_MANY_FOLLOWED_VIEWS');
  assert.equal((await call('PUT', `/views/${ids[0]}/follow`, { token: eric })).status, 204);
});

test('followers lose a view while it is unpublished and when it is deleted', async () => {
  const eric = await login('eric');
  const kakoshi = await login('kakoshi');
  const publish = async (published) => {
    const { body } = await call('PATCH', `/views/${FOLLOWED_VIEW}`, { token: kakoshi, body: { game: 'LOL', published } });
    await settle(kakoshi, body.id);
  };
  await publish(false);
  assert.deepEqual(await followedIds(eric), []);
  await publish(true);
  assert.deepEqual(await followedIds(eric), [FOLLOWED_VIEW]);

  await settle(kakoshi, (await call('DELETE', `/views/${FOLLOWED_VIEW}`, { token: kakoshi })).body.id);
  assert.deepEqual(await followedIds(eric), []);
  problem(await call('DELETE', `/views/${FOLLOWED_VIEW}/follow`, { token: eric }), 404, 'VIEW_NOT_FOLLOWED');
});

test('unknown routes answer 404 with no body', async () => {
  const res = await call('GET', '/nope', { token: await login('weewee') });
  assert.equal(res.status, 404);
  assert.equal(res.body, undefined);
});

// --- Invitations -----------------------------------------------------------------------------

const invite = (token, viewId) => call('POST', `/views/${viewId}/invitations`, { token });
const accept = (token, viewId, invitationToken) =>
  call('POST', `/views/${viewId}/invitations/accept`, { token, body: { token: invitationToken } });

test('an invited user becomes one more owner, stops following the view and the join keeps who invited them', async () => {
  const kakoshi = await login('kakoshi');
  const eric = await login('eric');
  const invitation = await invite(kakoshi, FOLLOWED_VIEW);
  assert.equal(invitation.status, 200);
  assert.match(invitation.body.token, /^[\w-]{43}$/);
  const expiresIn = new Date(invitation.body.expiresAt) - Date.now();
  assert.ok(expiresIn > 59 * 60 * 1000 && expiresIn <= 60 * 60 * 1000, invitation.body.expiresAt);

  const joined = await accept(eric, FOLLOWED_VIEW, invitation.body.token);
  assert.deepEqual([joined.body.type, joined.body.resourceId], ['VIEW_OWNER_TO_BE_JOINED', FOLLOWED_VIEW]);
  await settle(eric, joined.body.id);
  assert.deepEqual((await call('GET', `/views/${FOLLOWED_VIEW}`, { token: eric })).body.owners, ['kakoshi', 'eric']);
  assert.deepEqual(await followedIds(eric), []);
  const events = (await call('GET', `/operations/${joined.body.id}/events`, { token: await login('weewee') })).body;
  assert.deepEqual(events.map((e) => [e.eventType, e.data.invitedBy]),
    [['viewOwnerToBeJoined', 'kakoshi'], ['viewOwnerJoined', 'kakoshi']]);

  problem(await accept(await login('weewee'), FOLLOWED_VIEW, invitation.body.token), 404, 'INVITATION_NOT_VALID');
});

test('only owners invite, and only to published views that are not of a guild', async () => {
  const eric = await login('eric');
  const weewee = await login('weewee');
  problem(await invite(eric, 'unknown'), 404, 'NOT_FOUND');
  problem(await invite(eric, 'lol-view'), 403, 'FORBIDDEN');
  problem(await invite(weewee, TSALAB_VIEW), 400, 'GUILD_VIEW_NOT_INVITABLE');
  problem(await invite(eric, UNPUBLISHED_VIEW), 400, 'VIEW_NOT_PUBLISHED');
  problem(await invite(await login('service'), 'lol-view'), 403, 'FORBIDDEN');
});

test('an invitation is not wasted by an owner opening it nor by a request without token', async () => {
  const weewee = await login('weewee');
  const eric = await login('eric');
  const { token } = (await invite(weewee, 'lol-view')).body;

  problem(await accept(weewee, 'lol-view', token), 409, 'ALREADY_VIEW_OWNER');
  problem(await call('POST', '/views/lol-view/invitations/accept', { token: eric, body: {} }), 400, 'BAD_REQUEST');
  problem(await accept(eric, 'wow-classic-view', token), 404, 'INVITATION_NOT_VALID');
  problem(await accept(eric, 'lol-view', 'unknown'), 404, 'INVITATION_NOT_VALID');

  assert.equal((await accept(eric, 'lol-view', token)).status, 200);
});

test('an owner leaving a view keeps it for the others and takes their invitations with them', async () => {
  const weewee = await login('weewee');
  const eric = await login('eric');
  await settle(eric, (await accept(eric, 'lol-view', (await invite(weewee, 'lol-view')).body.token)).body.id);
  const pending = (await invite(weewee, 'lol-view')).body.token;

  const left = await call('DELETE', '/views/lol-view', { token: weewee });
  assert.equal(left.body.type, 'VIEW_OWNER_TO_BE_LEFT');
  await settle(weewee, left.body.id);

  assert.deepEqual((await call('GET', '/views/lol-view', { token: eric })).body.owners, ['eric']);
  problem(await accept(await login('kakoshi'), 'lol-view', pending), 404, 'INVITATION_NOT_VALID');
});
