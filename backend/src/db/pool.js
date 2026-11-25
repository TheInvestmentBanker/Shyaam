import pg from 'pg';
import { env } from '../config/env.js';

const { Pool } = pg;

/**
 * Detects whether a PostgreSQL connection string targets a Neon PgBouncer pooled endpoint.
 */
export function isNeonPooledUrl(rawUrl) {
  if (!rawUrl) return false;
  try {
    const parsed = new URL(rawUrl);
    return parsed.hostname.endsWith('.neon.tech') && parsed.hostname.includes('-pooler.');
  } catch {
    return false;
  }
}

/**
 * Determines whether TLS should be enabled for a given connection URL and explicit flag.
 */
export function shouldUseSsl(rawUrl, explicitSsl) {
  if (typeof explicitSsl === 'boolean') return explicitSsl;
  if (!rawUrl) return false;
  try {
    const parsed = new URL(rawUrl);
    if (parsed.hostname.endsWith('.neon.tech')) return true;
    const sslMode = (parsed.searchParams.get('sslmode') || '').toLowerCase();
    return ['require', 'verify-ca', 'verify-full'].includes(sslMode);
  } catch {
    return false;
  }
}

/**
 * Strips `channel_binding` from Neon connection URIs because `pg@8.x` does not reliably
 * support SCRAM-SHA-256-PLUS channel binding negotiation and can fail handshakes.
 */
export function sanitizeConnectionString(rawUrl) {
  if (!rawUrl) return rawUrl;
  try {
    const parsed = new URL(rawUrl);
    if (parsed.searchParams.has('channel_binding')) {
      parsed.searchParams.delete('channel_binding');
      return parsed.toString();
    }
    return rawUrl;
  } catch {
    return rawUrl;
  }
}

/**
 * Builds a pg.Pool configuration compatible with Neon PgBouncer transaction pooling
 * and Neon Free scale-to-zero cold starts.
 * Does not configure named prepared statements or session-level SET parameters.
 */
export function buildPoolConfig({
  connectionString = env.databaseUrl,
  ssl = env.dbSsl,
  max = env.dbPoolMax,
  idleTimeoutMillis = env.dbIdleTimeoutMs,
  connectionTimeoutMillis = env.dbConnectionTimeoutMs,
  allowExitOnIdle = false
} = {}) {
  const useSsl = shouldUseSsl(connectionString, ssl);
  return {
    connectionString: sanitizeConnectionString(connectionString),
    max,
    idleTimeoutMillis,
    connectionTimeoutMillis,
    keepAlive: true,
    keepAliveInitialDelayMillis: 10000,
    allowExitOnIdle,
    ssl: useSsl ? { rejectUnauthorized: true } : false
  };
}

export function createPool(overrides = {}) {
  const instance = new Pool(buildPoolConfig(overrides));
  instance.on('error', (err) => {
    // Log sanitized error metadata only — never log connection strings or credentials.
    console.error('[db] Unexpected idle PostgreSQL client error:', err?.code || err?.message || 'unknown');
  });
  return instance;
}

export const pool = createPool();

export async function query(text, params = [], targetPool = pool) {
  return targetPool.query(text, params);
}

/**
 * Executes a callback inside an explicit BEGIN/COMMIT transaction.
 * Compatible with Neon PgBouncer transaction pooling.
 * Safely guards ROLLBACK so dropped connections do not mask the original error
 * and broken sockets are discarded rather than returned to the pool.
 */
export async function withTransaction(fn, targetPool = pool) {
  const client = await targetPool.connect();
  let destroyClient = false;
  try {
    await client.query('BEGIN');
    const result = await fn(client);
    await client.query('COMMIT');
    return result;
  } catch (err) {
    try {
      await client.query('ROLLBACK');
    } catch (rollbackErr) {
      destroyClient = true;
      console.error(
        '[db] Transaction rollback failed (discarding broken client):',
        rollbackErr?.code || rollbackErr?.message || 'unknown'
      );
    }
    throw err;
  } finally {
    client.release(destroyClient);
  }
}
