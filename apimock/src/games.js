// Games, entity requests and entities, mirroring views/ViewsDomain.kt and entities/domain/*.
const { required, optional, nullable, field } = require('./schema');

// Enum order matters: it's the order of "allowed values" in INVALID_QUERY_PARAMETER errors.
const GAMES = {
  WOW: { param: 'wow', entityType: 'wow' },
  LOL: { param: 'lol', entityType: 'lol' },
  WOW_CLASSIC: { param: 'wow_classic', entityType: 'wow' },
  WOW_FOREVER: { param: 'wow_forever', entityType: 'wow_forever' },
};
const GAME_NAMES = Object.keys(GAMES);
const gameFromParam = (param) => GAME_NAMES.find((g) => GAMES[g].param === param);

const WOW_CLASSIC_MODES = ['ANNIVERSARY', 'ERA', 'ERA_HARDCORE'];
const WOW_MODES = ['DEFAULT', ...WOW_CLASSIC_MODES];
const isWowClassicMode = (mode) => WOW_CLASSIC_MODES.includes(mode);

const BLIZZARD_REGIONS = ['eu', 'us', 'kr', 'tw'];
const isBlizzardRegion = (region) => BLIZZARD_REGIONS.includes(region.toLowerCase());

const ROLE_LIMITS = {
  ADMIN: { maxViews: Infinity, maxFollowedViews: Infinity, maxEntities: Infinity },
  USER: { maxViews: 2, maxFollowedViews: 10, maxEntities: 10 },
  SERVICE: { maxViews: 0, maxFollowedViews: 0, maxEntities: 0 },
};
const ROLE_NAMES = Object.keys(ROLE_LIMITS);

// --- Request schemas -------------------------------------------------------------------------

const entityRequest = {
  poly: {
    wow: {
      name: required('string'),
      region: required('string'),
      realm: required('string'),
      blizzardId: optional('integer'),
      alias: optional('string'),
      mode: optional({ enum: WOW_MODES }),
    },
    lol: {
      name: required('string'),
      tag: required('string'),
      alias: optional('string'),
    },
    wow_forever: {
      name: required('string'),
      surname: field('string', { optional: true }),
      region: required('string'),
      blizzardId: optional('integer'),
      alias: optional('string'),
    },
  },
};

const extraArguments = {
  poly: {
    wow: { isGuild: required('boolean') },
    wow_classic: { mode: required({ enum: WOW_MODES }), isGuild: field('boolean', { optional: true }) },
  },
};
const game = { enum: GAME_NAMES };

const viewRequest = {
  object: {
    name: required('string'),
    published: required('boolean'),
    entities: required({ array: entityRequest }),
    game: required(game),
    featured: required('boolean'),
    extraArguments: optional(extraArguments),
  },
};

const viewPatchRequest = {
  object: {
    name: optional('string'),
    published: optional('boolean'),
    entities: optional({ array: entityRequest }),
    game: required(game),
    featured: optional('boolean'),
  },
};

const acceptInvitationRequest = { object: { token: required('string') } };

const entitiesExistRequest = {
  object: { entities: required({ array: entityRequest }), game: required(game) },
};

const guildExistsRequest = {
  object: {
    name: required('string'),
    region: required('string'),
    realm: optional('string'),
    game: field(game, { optional: true }),
    mode: optional({ enum: WOW_MODES }),
  },
};

const groupExistsRequest = {
  object: { ...guildExistsRequest.object, game: required(game) },
};

// --- Entity request helpers ------------------------------------------------------------------

const withDefaults = (req) => (req.type === 'wow_forever' ? { surname: '', ...req } : req);

const normalize = (req) => {
  const r = withDefaults(req);
  if (r.type === 'wow') return { ...r, name: r.name.toLowerCase() };
  if (r.type === 'wow_forever') return { ...r, name: r.name.toLowerCase(), surname: r.surname.toLowerCase() };
  return r;
};

const withMode = (req, mode) => {
  if (req.type !== 'wow') return req;
  const { mode: _ignored, ...rest } = req;
  return mode ? { ...rest, mode } : rest;
};

const belongsTo = (req, gameName) => GAMES[gameName].entityType === req.type;
const hasValidRegion = (req) => (req.type === 'lol' ? true : isBlizzardRegion(req.region));
const isBlank = (s) => s.trim() === '';
const missesSurname = (req) => req.type === 'wow_forever' && isBlank(req.surname ?? '');
const hasSurname = (req) => req.type === 'wow_forever' && !isBlank(req.surname ?? '');

// EntityRequest.toResponse(): no type discriminator in EntitiesExistResponse.
const toEntityResponse = (req) => {
  if (req.type === 'wow') return { name: req.name, region: req.region, realm: req.realm };
  if (req.type === 'lol') return { name: req.name, tag: req.tag };
  return { name: req.name, surname: req.surname ?? '', region: req.region };
};

// Whether an entity request designates an already tracked entity (EntityRequest.same).
const sameEntity = (req, entity) => {
  if (req.type !== entity.type) return false;
  if ((req.mode ?? null) !== (entity.mode ?? null)) return false;
  if (req.blizzardId != null && entity.blizzardId != null) return req.blizzardId === entity.blizzardId;
  if (req.type === 'wow') return req.name === entity.name && req.region === entity.region && req.realm === entity.realm;
  if (req.type === 'lol') return req.name === entity.name && req.tag === entity.tag;
  return req.name === entity.name && (req.surname ?? '') === entity.surname && req.region === entity.region;
};

// Whether two guild requests designate the same guild of a game: case-insensitive, WoW Forever guilds have no realm
// and WoW Classic guilds of different modes are different guilds.
const sameGuild = (game, a, b) => {
  const same = (x, y) => (x ?? '').toLowerCase() === (y ?? '').toLowerCase();
  return same(a.name, b.name) && same(a.region, b.region) && (game === 'WOW_FOREVER' || same(a.realm, b.realm))
    && (game !== 'WOW_CLASSIC' || a.mode === b.mode);
};

// Entity JSON, field order as in the Kotlin data classes.
const entityJson = (e) => {
  if (e.type === 'wow') {
    const json = { type: 'wow', id: e.id, name: e.name, region: e.region, realm: e.realm, blizzardId: e.blizzardId };
    return e.mode ? { ...json, mode: e.mode } : json;
  }
  if (e.type === 'lol') {
    return { type: 'lol', id: e.id, name: e.name, tag: e.tag, puuid: e.puuid, summonerIcon: e.summonerIcon, summonerLevel: e.summonerLevel };
  }
  return { type: 'wow_forever', id: e.id, name: e.name, surname: e.surname, region: e.region, blizzardId: e.blizzardId };
};

module.exports = {
  GAMES,
  GAME_NAMES,
  gameFromParam,
  WOW_CLASSIC_MODES,
  isWowClassicMode,
  isBlizzardRegion,
  ROLE_LIMITS,
  ROLE_NAMES,
  schemas: {
    entityRequest, viewRequest, viewPatchRequest, acceptInvitationRequest, entitiesExistRequest, guildExistsRequest, groupExistsRequest,
    syncEntityRequest: { object: { entity: required(entityRequest), game: required(game) } },
  },
  normalize,
  withMode,
  belongsTo,
  hasValidRegion,
  missesSurname,
  hasSurname,
  toEntityResponse,
  sameEntity,
  sameGuild,
  entityJson,
};
