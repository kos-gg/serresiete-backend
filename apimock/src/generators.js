// Fake but well-shaped Data payloads (datacache/domain/*Data.kt), deterministic per entity so
// repeated syncs of the same character look stable. Optional fields that would be null are
// omitted, like the backend's Json (encodeDefaults = false).
const path = require('path');

const resources = path.join(__dirname, '..', 'resources');
const season = require(path.join(resources, 'season.json'));
const classicTemplates = require(path.join(resources, 'wow-classic-data.json')).data;
const lolTemplates = require(path.join(resources, 'lol-data.json')).data;
const lolCachedTemplates = require(path.join(resources, 'lol-cached-data.json')).data;

const hash = (s) => {
  let h = 2166136261;
  for (const c of String(s)) h = Math.imul(h ^ c.codePointAt(0), 16777619);
  return h >>> 0;
};
// mulberry32
const rng = (seed) => {
  let a = hash(seed);
  return () => {
    a = (a + 0x6d2b79f5) | 0;
    let t = Math.imul(a ^ (a >>> 15), 1 | a);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
};
const int = (r, min, max) => min + Math.floor(r() * (max - min + 1));
const pick = (r, list) => list[Math.floor(r() * list.length)];
const round = (n, d = 1) => Math.round(n * 10 ** d) / 10 ** d;
const capitalize = (s) => s.charAt(0).toUpperCase() + s.slice(1);
const clone = (o) => JSON.parse(JSON.stringify(o));

const SPECS = {
  Warrior: [[71, 'Arms', 'dps'], [72, 'Fury', 'dps'], [73, 'Protection', 'tank']],
  Paladin: [[65, 'Holy', 'healer'], [66, 'Protection', 'tank'], [70, 'Retribution', 'dps']],
  Hunter: [[253, 'Beast Mastery', 'dps'], [254, 'Marksmanship', 'dps'], [255, 'Survival', 'dps']],
  Rogue: [[259, 'Assassination', 'dps'], [260, 'Outlaw', 'dps'], [261, 'Subtlety', 'dps']],
  Priest: [[256, 'Discipline', 'healer'], [257, 'Holy', 'healer'], [258, 'Shadow', 'dps']],
  'Death Knight': [[250, 'Blood', 'tank'], [251, 'Frost', 'dps'], [252, 'Unholy', 'dps']],
  Shaman: [[262, 'Elemental', 'dps'], [263, 'Enhancement', 'dps'], [264, 'Restoration', 'healer']],
  Mage: [[62, 'Arcane', 'dps'], [63, 'Fire', 'dps'], [64, 'Frost', 'dps']],
  Warlock: [[265, 'Affliction', 'dps'], [266, 'Demonology', 'dps'], [267, 'Destruction', 'dps']],
  Monk: [[268, 'Brewmaster', 'tank'], [270, 'Mistweaver', 'healer'], [269, 'Windwalker', 'dps']],
  Druid: [[102, 'Balance', 'dps'], [103, 'Feral', 'dps'], [104, 'Guardian', 'tank'], [105, 'Restoration', 'healer']],
  'Demon Hunter': [[577, 'Havoc', 'dps'], [581, 'Vengeance', 'tank']],
  Evoker: [[1467, 'Devastation', 'dps'], [1468, 'Preservation', 'healer'], [1473, 'Augmentation', 'dps']],
};
const RACES = {
  alliance: ['Human', 'Dwarf', 'Night Elf', 'Gnome', 'Draenei', 'Worgen', 'Void Elf', 'Dracthyr'],
  horde: ['Orc', 'Undead', 'Tauren', 'Troll', 'Blood Elf', 'Goblin', 'Nightborne', 'Dracthyr'],
};
const AFFIXES = ['Tyrannical', 'Fortified', "Xal'atath's Bargain: Ascendant", "Xal'atath's Guile", 'Challenger\'s Peril'];
const GUILDS = ['Los Tryhards', 'TSALAB', 'Method', 'Echo', null, null];

const spec = ([id, name, role]) => ({ id, name, role });

const run = (r, entityKey, i, specTuple) => {
  const dungeon = season.dungeons[i % season.dungeons.length];
  const keyLevel = int(r, 8, 16);
  const dungeonTimeMs = int(r, 28, 40) * 60000;
  const upgrades = int(r, 0, 3);
  const clearTimeMs = upgrades > 0 ? Math.round(dungeonTimeMs * (0.6 + r() * 0.35)) : Math.round(dungeonTimeMs * (1 + r() * 0.2));
  const runId = hash(`${entityKey}-run-${i}`);
  const completed = new Date(Date.now() - int(r, 1, 60) * 86400000);
  const result = {
    runId,
    dungeonId: dungeon.dungeonId,
    dungeon: dungeon.name,
    shortName: dungeon.shortName,
    keyLevel,
    upgrades,
    dateCompleted: completed.toISOString(),
    clearTimeMs,
    dungeonTimeMs,
    score: round(125 + keyLevel * 15 + upgrades * 5 + r() * 10),
    url: `https://raider.io/mythic-plus-runs/season-${season.slug}/${runId}`,
    affixes: [pick(r, AFFIXES), pick(r, AFFIXES)].map((name) => ({ name })),
  };
  if (specTuple) result.spec = spec(specTuple);
  return result;
};

const wow = (entity) => {
  const r = rng(`wow-${entity.id}-${entity.name}`);
  const cls = pick(r, Object.keys(SPECS));
  const specTuple = pick(r, SPECS[cls]);
  const faction = pick(r, ['alliance', 'horde']);
  const score = round(1500 + r() * 2000);
  const bestRuns = season.dungeons.slice(0, int(r, 4, season.dungeons.length)).map((_, i) => {
    const runData = run(r, entity.id, i, specTuple);
    const enriched = { run: runData };
    if (r() > 0.5) {
      enriched.details = {
        members: Array.from({ length: 5 }, (_, m) => {
          const memberClass = m === 0 ? cls : pick(r, Object.keys(SPECS));
          const memberSpec = m === 0 ? specTuple : pick(r, SPECS[memberClass]);
          return {
            name: m === 0 ? capitalize(entity.name) : `Member${int(r, 100, 999)}`,
            realm: capitalize(entity.realm),
            class: memberClass,
            spec: spec(memberSpec),
            race: pick(r, RACES[faction]),
            itemLevel: int(r, 630, 680),
          };
        }),
      };
    }
    return enriched;
  });
  const recentRuns = Array.from({ length: int(r, 0, 4) }, (_, i) => run(r, `${entity.id}-recent`, i + 3, specTuple));
  const data = {
    type: 'wow',
    id: entity.blizzardId ?? entity.id,
    name: capitalize(entity.name),
    realm: capitalize(entity.realm),
    region: entity.region,
    score,
    class: cls,
    spec: specTuple[1],
    quantile: round(r() * 100, 2),
    mythicPlusRanks: {
      overall: { world: int(r, 1000, 200000), region: int(r, 500, 90000), realm: int(r, 1, 3000) },
      class: { world: int(r, 100, 20000), region: int(r, 50, 9000), realm: int(r, 1, 300) },
      specs: SPECS[cls].map((s) => ({
        name: s[1],
        score: s === specTuple ? score : round(r() * score),
        world: int(r, 100, 50000),
        region: int(r, 50, 20000),
        realm: int(r, 1, 500),
      })),
    },
    mythicPlusBestRuns: bestRuns,
    race: pick(r, RACES[faction]),
    faction,
    equippedItemLevel: round(640 + r() * 40, 2),
  };
  if (recentRuns.length) data.mythicPlusRecentRuns = recentRuns;
  const guild = pick(r, GUILDS);
  if (guild) data.guild = guild;
  return data;
};

// WoW Classic: real Blizzard payloads from the fixture. Fixture characters keep their exact data,
// anyone else gets a fixture character renamed after them.
const wowClassic = (entity) => {
  const exact = classicTemplates.find((t) => t.name.toLowerCase() === entity.name && t.realm.toLowerCase() === entity.realm);
  if (exact) return clone(exact);
  const r = rng(`wow_classic-${entity.id}-${entity.name}`);
  const template = clone(classicTemplates[hash(entity.name) % classicTemplates.length]);
  return {
    ...template,
    id: entity.blizzardId ?? entity.id,
    name: capitalize(entity.name),
    level: int(r, 10, 60),
    isDead: entity.name.includes('dead'),
    realm: capitalize(entity.realm),
    region: entity.region,
    lastLogin: new Date(Date.now() - int(r, 1, 72) * 3600000).toISOString(),
  };
};

const FOREVER_CLASSES = ['Warrior', 'Paladin', 'Hunter', 'Rogue', 'Priest', 'Shaman', 'Mage', 'Warlock', 'Druid'];
const FOREVER_TREES = {
  Warrior: ['Arms', 'Fury', 'Protection'], Paladin: ['Holy', 'Protection', 'Retribution'],
  Hunter: ['Beast Mastery', 'Marksmanship', 'Survival'], Rogue: ['Assassination', 'Combat', 'Subtlety'],
  Priest: ['Discipline', 'Holy', 'Shadow'], Shaman: ['Elemental', 'Enhancement', 'Restoration'],
  Mage: ['Arcane', 'Fire', 'Frost'], Warlock: ['Affliction', 'Demonology', 'Destruction'],
  Druid: ['Balance', 'Feral Combat', 'Restoration'],
};
const PROFESSIONS = [
  [164, 'Blacksmithing'], [165, 'Leatherworking'], [171, 'Alchemy'], [182, 'Herbalism'],
  [186, 'Mining'], [197, 'Tailoring'], [202, 'Engineering'], [333, 'Enchanting'], [393, 'Skinning'],
];
const SECONDARY = [[129, 'First Aid'], [185, 'Cooking'], [356, 'Fishing']];
const ICON = (name) => `https://render.worldofwarcraft.com/eu/icons/56/${name}.jpg`;

const RACE_IDS = { Human: 1, Orc: 2, Dwarf: 3, 'Night Elf': 4, Undead: 5, Tauren: 6, Gnome: 7, Troll: 8 };
// Option and choice ids of Wowhead's live model viewer (WoW Classic fixtures use the classic ones).
const FOREVER_CUSTOMIZATIONS = {
  Human: { Male: [[9, 2], [10, 21], [11, 45], [12, 62], [13, 77]], Female: [[14, 86], [15, 103], [16, 133], [17, 157]] },
  Orc: { Male: [[19, 354], [20, 385], [21, 403], [22, 416], [23, 428]], Female: [[25, 441], [26, 473], [27, 491], [28, 506], [29, 518]] },
  Dwarf: { Male: [[30, 525], [31, 552], [32, 572], [33, 591], [34, 605]], Female: [[35, 616], [36, 635], [37, 655], [38, 676]] },
  'Night Elf': { Male: [[40, 696], [41, 720], [42, 738], [43, 750], [44, 8106]], Female: [[49, 802], [50, 826], [51, 844], [52, 859], [53, 871]] },
  Undead: { Male: [[58, 913], [59, 921], [60, 948], [61, 961], [62, 967]], Female: [[63, 985], [64, 992], [65, 1012], [66, 1027], [67, 1038]] },
  Tauren: { Male: [[68, 1046], [378, 1075], [71, 1085], [72, 1101], [73, 1108]], Female: [[74, 1115], [379, 1136], [77, 1144], [78, 1162], [79, 1170]] },
  Gnome: { Male: [[80, 1175], [81, 1186], [82, 1200], [83, 1215], [84, 1228]], Female: [[85, 1236], [86, 1247], [87, 1261], [88, 1277], [89, 1290]] },
  Troll: { Male: [[90, 1297], [91, 1316], [92, 1326], [93, 1339], [94, 1353]], Female: [[95, 1364], [96, 1383], [97, 1395], [98, 1407], [99, 1421]] },
};

const wowForever = (entity) => {
  const r = rng(`wow_forever-${entity.id}-${entity.name}`);
  const characterClass = pick(r, FOREVER_CLASSES);
  const faction = pick(r, ['Alliance', 'Horde']);
  const level = int(r, 5, 60);
  const template = classicTemplates[hash(entity.name) % classicTemplates.length];
  const ilvl = Math.max(1, Math.round(level * (0.9 + r() * 0.3)));
  const race = pick(r, faction === 'Alliance' ? ['Human', 'Dwarf', 'Night Elf', 'Gnome'] : ['Orc', 'Undead', 'Tauren', 'Troll']);
  const gender = pick(r, ['Male', 'Female']);
  const data = {
    type: 'wow_forever',
    id: entity.blizzardId ?? entity.id,
    name: capitalize(entity.name),
    surname: capitalize(entity.surname),
    region: entity.region,
    level,
    averageItemLevel: ilvl,
    equippedItemLevel: ilvl,
    characterClass,
    race,
    gender,
    faction,
    guild: pick(r, GUILDS),
    experience: int(r, 0, 200000),
    ruleset: pick(r, ['PvP', 'PvE']),
    lastLogin: new Date(Date.now() - int(r, 1, 96) * 3600000).toISOString(),
    items: clone(template.items),
    talentGroups: [true, false].map((active) => ({
      active,
      specializations: FOREVER_TREES[characterClass].map((tree) => ({
        name: tree,
        points: int(r, 0, Math.max(0, level - 9)),
        talents: Array.from({ length: int(r, 1, 4) }, (_, i) => ({
          name: `${tree} Talent ${i + 1}`,
          spellId: int(r, 10000, 30000),
          rank: int(r, 1, 5),
          description: `Improves your ${tree.toLowerCase()} abilities by ${int(r, 1, 10)}%.`,
          icon: ICON('inv_misc_questionmark'),
        })),
      })),
    })),
    stats: clone(template.stats),
    avatar: template.avatar,
    pvp: { honorableKills: int(r, 0, 5000), rank: int(r, 0, 14) },
    professions: {
      primaries: [pick(r, PROFESSIONS), pick(r, PROFESSIONS)]
        .filter((p, i, all) => all.findIndex((q) => q[0] === p[0]) === i)
        .map(([id, name]) => ({ id, name, skillPoints: int(r, 1, 300), maxSkillPoints: 300, icon: ICON(`trade_${name.toLowerCase()}`) })),
      secondaries: SECONDARY.slice(0, int(r, 0, 3))
        .map(([id, name]) => ({ id, name, skillPoints: int(r, 1, 300), maxSkillPoints: 300, icon: ICON(`trade_${name.toLowerCase().replace(' ', '')}`) })),
    },
  };
  if (template.appearance) {
    data.appearance = {
      raceId: RACE_IDS[race],
      customizations: FOREVER_CUSTOMIZATIONS[race][gender].map(([optionId, choiceId]) => ({ optionId, choiceId })),
      items: clone(template.appearance.items),
    };
  }
  return data;
};

// League of Legends: real Riot-derived payloads from the fixtures (lol-cached-data.json is an older
// snapshot of the same summoners), renamed after the entity when it isn't a fixture summoner.
const lol = (entity, older) => {
  const templates = older ? lolCachedTemplates : lolTemplates;
  const template = templates.find((t) => t.summonerName === entity.name && t.summonerTag === entity.tag) ??
    templates[hash(`${entity.name}#${entity.tag}`) % templates.length];
  return {
    ...clone(template),
    summonerIcon: entity.summonerIcon,
    summonerLevel: entity.summonerLevel,
    summonerName: entity.name,
    summonerTag: entity.tag,
  };
};

// `older` asks for an earlier snapshot when the fixtures have one (only LoL does).
const generateData = (game, entity, { older = false } = {}) => {
  switch (game) {
    case 'WOW':
      return wow(entity);
    case 'WOW_CLASSIC':
      return wowClassic(entity);
    case 'WOW_FOREVER':
      return wowForever(entity);
    case 'LOL':
      return lol(entity, older);
    default:
      throw new Error(`unknown game ${game}`);
  }
};

// Fields Riot gives a new summoner, deterministic per name#tag.
const lolSummoner = (name, tag) => {
  const r = rng(`lol-${name}#${tag}`);
  return {
    puuid: Buffer.from(`${name}#${tag}`).toString('base64url').padEnd(78, 'x').slice(0, 78),
    summonerIcon: int(r, 1, 6000),
    summonerLevel: int(r, 30, 900),
  };
};

const blizzardId = (key) => 100000000 + (hash(key) % 900000000);

// Members of a guild roster, used for guild views.
const guildRoster = (game, guild) => {
  const r = rng(`guild-${game}-${guild.name}-${guild.region}`);
  return Array.from({ length: int(r, 6, 12) }, (_, i) => {
    const name = `${guild.name.replace(/\W/g, '').slice(0, 6) || 'member'}${i + 1}`.toLowerCase();
    if (game === 'WOW_FOREVER') return { type: 'wow_forever', name, surname: `clan${i + 1}`, region: guild.region };
    return { type: 'wow', name, region: guild.region, realm: guild.realm };
  });
};

// Group JSON of a guild, field order as in the Kotlin data classes.
const groupJson = (game, { name, region, realm = null, mode = null }) => {
  const id = blizzardId(`guild-${game}-${name}-${region}-${realm}${mode ? `-${mode}` : ''}`);
  return game === 'WOW_FOREVER'
    ? { type: 'wow_forever', name, region, blizzardId: id }
    : { type: 'wow', name, realm, region, blizzardId: id, ...(mode && { mode }) };
};

module.exports = { generateData, lolSummoner, blizzardId, guildRoster, groupJson, season };
