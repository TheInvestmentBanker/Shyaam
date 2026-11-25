import { env } from '../config/env.js';
import { assertUploadsEnabled } from '../services/storageService.js';

/**
 * Reusable Express middleware factory that enforces upload availability BEFORE
 * Multer multipart parsing or any database activity occurs.
 *
 * When uploads are disabled, forwards AppError(503, 'UPLOADS_DISABLED', ...)
 * to the centralized error handler immediately.
 */
export function createUploadsEnabledMiddleware(configProvider = () => env) {
  return function requireUploadsEnabledMiddleware(_req, _res, next) {
    try {
      const cfg = typeof configProvider === 'function' ? configProvider() : configProvider;
      assertUploadsEnabled(cfg);
      return next();
    } catch (err) {
      return next(err);
    }
  };
}

export const requireUploadsEnabled = createUploadsEnabledMiddleware();
