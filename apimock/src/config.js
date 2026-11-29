const number = (name, fallback) => (process.env[name] !== undefined ? Number(process.env[name]) : fallback);

module.exports = {
  port: number('PORT', 8080),
  // How long a view/entity operation stays PENDING before it completes (or fails).
  operationDelayMs: number('MOCK_OPERATION_DELAY_MS', 3000),
  // How long a task stays PENDING before it finishes.
  taskDelayMs: number('MOCK_TASK_DELAY_MS', 2000),
  jwtSecret: process.env.MOCK_JWT_SECRET ?? 'apimock-secret',
  jwtIssuer: 'apimock',
  accessTokenMinutes: number('MOCK_ACCESS_TOKEN_MINUTES', 15),
  refreshTokenMinutes: 30 * 24 * 60,
  // Cached entity data older than this is returned together with a sync operation, like the backend.
  staleDataMinutes: 15,
  // cacheGameViewDataTask refuses to sync the same view again within this window.
  viewSyncCooldownSeconds: number('VIEW_SYNC_COOLDOWN_SECONDS', 300),
};
