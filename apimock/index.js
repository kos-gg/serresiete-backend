const config = require('./src/config');
const { createApp } = require('./src/app');

createApp().listen(config.port, () => {
  console.log(`Mock server running at http://localhost:${config.port}/api`);
});
