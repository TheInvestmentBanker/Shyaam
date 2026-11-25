import express from 'express';
import cors from 'cors';
import helmet from 'helmet';
import pinoHttp from 'pino-http';
import { env } from './config/env.js';
import { query } from './db/pool.js';
import { generalApiLimiter } from './middleware/rateLimiter.js';
import { logger, errorHandler, notFoundHandler } from './middleware/errorHandler.js';

import authRoutes from './routes/v1/auth.js';
import requestsRoutes from './routes/v1/requests.js';
import contactsRoutes from './routes/v1/contacts.js';
import assistanceRoutes from './routes/v1/assistance.js';
import leaderboardRoutes from './routes/v1/leaderboard.js';
import notificationsRoutes from './routes/v1/notifications.js';
import adsRoutes from './routes/v1/ads.js';
import reportsRoutes from './routes/v1/reports.js';
import adminRoutes from './routes/v1/admin.js';

export function createApp() {
  const app = express();

  app.set('trust proxy', env.trustProxy);
  app.use(helmet());
  app.use(
    cors({
      origin(origin, callback) {
        // Native Android app requests do not send a browser Origin header.
        if (!origin) {
          callback(null, true);
          return;
        }
        if (env.corsOrigins.includes(origin)) {
          callback(null, true);
          return;
        }
        // In local development only, allow arbitrary origins when CORS_ORIGINS is unset.
        if (!env.isProd && env.corsOrigins.length === 0) {
          callback(null, true);
          return;
        }
        callback(null, false);
      },
      credentials: false
    })
  );
  app.use(express.json({ limit: '1mb' }));
  app.use(pinoHttp({ logger }));
  app.use('/v1', generalApiLimiter);

  const healthHandler = async (_req, res) => {
    try {
      await query('SELECT 1');
      res.status(200).json({
        status: 'ok',
        service: 'shyaam-api',
        version: '1.0.0',
        database: 'connected',
        timestamp: new Date().toISOString()
      });
    } catch {
      res.status(503).json({
        status: 'degraded',
        service: 'shyaam-api',
        database: 'unavailable',
        timestamp: new Date().toISOString()
      });
    }
  };

  app.get('/health', healthHandler);
  app.get('/v1/health', healthHandler);

  app.use('/v1/auth', authRoutes);
  app.use('/v1/requests', requestsRoutes);
  app.use('/v1/contacts', contactsRoutes);
  app.use('/v1/assistance', assistanceRoutes);
  app.use('/v1/leaderboard', leaderboardRoutes);
  app.use('/v1/notifications', notificationsRoutes);
  app.use('/v1/ads', adsRoutes);
  app.use('/v1/reports', reportsRoutes);
  app.use('/v1/admin', adminRoutes);

  app.use(notFoundHandler);
  app.use(errorHandler);

  return app;
}
