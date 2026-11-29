// Query parameter parsing shared by routes.
const { Problems } = require('./problems');

const positiveInt = (param, value) => {
  if (value === undefined) return null;
  const n = /^[+-]?\d+$/.test(value) ? Number(value) : NaN;
  if (!Number.isSafeInteger(n) || n < 1) throw Problems.invalidQueryParameter(param, value, ['a positive integer']);
  return n;
};

module.exports = { positiveInt };
