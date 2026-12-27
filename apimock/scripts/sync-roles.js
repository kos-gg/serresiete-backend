// Rebuilds resources/seed/roles.json (activities per role and subscription names) by replaying the
// statements of the backend's prod migrations in order. Run it after adding a migration that touches
// activities, roles_activities or subscriptions: `npm run sync-roles`.
const fs = require('fs');
const path = require('path');

const migrationsDir = path.join(__dirname, '..', '..', 'src', 'main', 'resources', 'db', 'migration', 'prod');
const output = path.join(__dirname, '..', 'resources', 'seed', 'roles.json');

const files = fs.readdirSync(migrationsDir).filter((f) => f.endsWith('.sql')).sort();
// Some migrations don't end with ';', so join them with one to keep statements apart.
const sql = files.map((f) => fs.readFileSync(path.join(migrationsDir, f), 'utf8')).join(';\n');

const roles = {};
const activities = new Set();
const subscriptions = [];
const unhandled = [];

for (const raw of sql.split(';')) {
  const s = raw.replace(/--.*$/gm, '').trim();
  if (!s) continue;
  let m;
  if ((m = s.match(/^insert into activities\s*(?:\(\w+\))?\s*values\s*(.*)$/is))) {
    for (const v of m[1].match(/'[^']*'/g)) activities.add(v.slice(1, -1));
  } else if ((m = s.match(/^insert into roles_activities\s*(?:\([^)]*\))?\s*values\s*(.*)$/is))) {
    for (const [, role, activity] of m[1].matchAll(/\(\s*'([^']*)'\s*,\s*'([^']*)'\s*\)/g)) {
      (roles[role] ??= new Set()).add(activity);
    }
  } else if ((m = s.match(/^delete from roles_activities where activity\s*=\s*'([^']*)'$/i))) {
    for (const set of Object.values(roles)) set.delete(m[1]);
  } else if ((m = s.match(/^delete from roles_activities where role\s*=\s*'([^']*)' and activity\s*=\s*'([^']*)'$/i))) {
    roles[m[1]]?.delete(m[2]);
  } else if ((m = s.match(/^delete from activities where activity\s*=\s*'([^']*)'$/i))) {
    activities.delete(m[1]);
  } else if ((m = s.match(/^update roles_activities set activity\s*=\s*'([^']*)' where activity\s*=\s*'([^']*)'$/i))) {
    for (const set of Object.values(roles)) if (set.delete(m[2])) set.add(m[1]);
  } else if ((m = s.match(/^update activities set activity\s*=\s*'([^']*)' where activity\s*=\s*'([^']*)'$/i))) {
    if (activities.delete(m[2])) activities.add(m[1]);
  } else if ((m = s.match(/^insert into subscriptions\s*\(name\)\s*values\s*\('([^']*)'\)$/i))) {
    subscriptions.push(m[1]);
  } else if ((m = s.match(/^update subscriptions set name\s*=\s*'([^']*)' where name\s*=\s*'([^']*)'$/i))) {
    const i = subscriptions.indexOf(m[2]);
    if (i >= 0) subscriptions[i] = m[1];
  } else if (/^(insert|delete|update)\b/i.test(s) && /\b(roles_activities|activities|subscriptions)\b/i.test(s)) {
    unhandled.push(s.slice(0, 150));
  }
}

if (unhandled.length) {
  console.error('Statements this script does not understand, update it:\n' + unhandled.join('\n'));
  process.exit(1);
}

// Activities granted to a role always exist for the API, even if the migrations never inserted them.
Object.values(roles).forEach((set) => set.forEach((a) => activities.add(a)));

const result = {
  activities: [...activities].sort(),
  roles: Object.fromEntries(Object.entries(roles).map(([role, set]) => [role.toUpperCase(), [...set].sort()])),
  subscriptions,
};
fs.mkdirSync(path.dirname(output), { recursive: true });
fs.writeFileSync(output, JSON.stringify(result, null, 2) + '\n');
console.log(`Wrote ${path.relative(process.cwd(), output)}: ${result.activities.length} activities, ` +
  Object.entries(result.roles).map(([r, a]) => `${r} ${a.length}`).join(', '));
