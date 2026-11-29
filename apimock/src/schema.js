// Strict request decoding, like kotlinx.serialization with the backend's Json config:
// unknown keys, missing required keys, wrong types and unknown enum/discriminator values are all a 400.
const { Problems } = require('./problems');

const fail = () => {
  throw Problems.malformedBody();
};

// Field helpers. `optional` = the Kotlin property has a default, `nullable` = its type is nullable.
const field = (schema, { optional = false, nullable = false } = {}) => ({ schema, optional, nullable });
const required = (schema) => field(schema);
const optional = (schema) => field(schema, { optional: true, nullable: true });
const nullable = (schema) => field(schema, { nullable: true });

const decode = (schema, value) => {
  if (typeof schema === 'string') {
    switch (schema) {
      case 'string':
        return typeof value === 'string' ? value : fail();
      case 'boolean':
        return typeof value === 'boolean' ? value : fail();
      case 'integer':
        return Number.isInteger(value) ? value : fail();
      default:
        throw new Error(`unknown schema ${schema}`);
    }
  }
  if (schema.enum) return schema.enum.includes(value) ? value : fail();
  if (schema.array) return Array.isArray(value) ? value.map((v) => decode(schema.array, v)) : fail();
  if (schema.map) {
    if (!isObject(value)) fail();
    return Object.fromEntries(Object.entries(value).map(([k, v]) => [k, decode(schema.map, v)]));
  }
  if (schema.object) return decodeObject(schema.object, value);
  if (schema.poly) {
    if (!isObject(value) || typeof value.type !== 'string' || !schema.poly[value.type]) fail();
    const { type, ...rest } = value;
    return { type, ...decodeObject(schema.poly[type], rest) };
  }
  throw new Error('unknown schema');
};

const isObject = (v) => v !== null && typeof v === 'object' && !Array.isArray(v);

const decodeObject = (fields, value) => {
  if (!isObject(value)) fail();
  for (const key of Object.keys(value)) if (!(key in fields)) fail();
  const result = {};
  for (const [key, spec] of Object.entries(fields)) {
    if (!(key in value)) {
      if (!spec.optional) fail();
      continue;
    }
    if (value[key] === null) {
      if (!spec.nullable) fail();
      result[key] = null;
    } else {
      result[key] = decode(spec.schema, value[key]);
    }
  }
  return result;
};

// Decodes req.body or throws the same errors the backend's call.receive() produces.
const receive = (req, schema) => {
  if (!req.is('application/json')) throw Problems.unsupportedMediaType();
  return decode(schema, req.body);
};

module.exports = { decode, receive, required, optional, nullable, field };
