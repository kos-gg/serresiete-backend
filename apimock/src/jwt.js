// Minimal HS256 JWT, enough to issue tokens shaped like the backend's (claims: username, mode, activities).
const crypto = require('crypto');

const encode = (value) => Buffer.from(JSON.stringify(value)).toString('base64url');
const signature = (data, secret) => crypto.createHmac('sha256', secret).update(data).digest('base64url');

const sign = (payload, secret) => {
  const data = `${encode({ alg: 'HS256', typ: 'JWT' })}.${encode(payload)}`;
  return `${data}.${signature(data, secret)}`;
};

// Returns the payload when the signature is valid, otherwise null. Expiry is checked by the caller.
const verify = (token, secret) => {
  const parts = token.split('.');
  if (parts.length !== 3) return null;
  const expected = Buffer.from(signature(`${parts[0]}.${parts[1]}`, secret));
  const actual = Buffer.from(parts[2]);
  if (expected.length !== actual.length || !crypto.timingSafeEqual(expected, actual)) return null;
  try {
    return JSON.parse(Buffer.from(parts[1], 'base64url').toString('utf8'));
  } catch {
    return null;
  }
};

module.exports = { sign, verify };
