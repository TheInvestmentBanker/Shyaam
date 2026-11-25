import { createApp } from './app.js';
import { env } from './config/env.js';
import { pool } from './db/pool.js';
import { logger } from './middleware/errorHandler.js';

const app = createApp();

const server = app.listen(env.port, env.host, () => {
  logger.info({ host: env.host, port: env.port, env: env.nodeEnv }, 'Shyaam API server listening');
});

function shutdown(signal) {
  logger.info({ signal }, 'Shutting down Shyaam API server gracefully');
  server.close(async () => {
    await pool.end();
    process.exit(0);
  });
}

process.on('SIGINT', () => shutdown('SIGINT'));
process.on('SIGTERM', () => shutdown('SIGTERM'));
