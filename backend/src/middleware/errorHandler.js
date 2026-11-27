import pino from 'pino';
import { ZodError } from 'zod';
import { env } from '../config/env.js';
import { AppError } from '../utils/appError.js';
import { recordRuntimeError } from '../services/opsTelemetryService.js';

export { AppError };

export const logger = pino({
  level: env.logLevel,
  redact: {
    paths: [
      'req.headers.authorization',
      'req.headers.cookie',
      'req.body.password',
      'req.body.currentPassword',
      'req.body.newPassword',
      'req.body.refreshToken',
      'req.body.token',
      'req.body.mobileNumber',
      'req.body.fcmToken',
      'req.body.sharedContactDetail',
      'req.body.contactPreferences',
      'req.body.contactPreferences.whatsappNumber',
      'req.body.contactPreferences.alternativeEmail',
      'req.body.contactPreferences.instagramProfile',
      'req.body.contactPreferences.facebookProfile',
      'res.headers["set-cookie"]'
    ],
    censor: '[REDACTED]'
  }
});

export function asyncHandler(fn) {
  return (req, res, next) => {
    Promise.resolve(fn(req, res, next)).catch(next);
  };
}

export function notFoundHandler(req, res) {
  res.status(404).json({
    error: {
      code: 'NOT_FOUND',
      message: `Route ${req.method} ${req.originalUrl} not found`
    }
  });
}

export function errorHandler(err, req, res, _next) {
  if (err instanceof ZodError) {
    return res.status(400).json({
      error: {
        code: 'VALIDATION_ERROR',
        message: 'One or more fields are invalid.',
        details: err.issues.map((issue) => ({
          field: issue.path.join('.'),
          message: issue.message
        }))
      }
    });
  }

  if (err instanceof AppError) {
    if (err.statusCode >= 500) {
      recordRuntimeError({
        method: req.method,
        path: req.originalUrl,
        statusCode: err.statusCode,
        code: err.code,
        message: err.message
      });
    }
    return res.status(err.statusCode).json({
      error: {
        code: err.code,
        message: err.message,
        ...(err.details ? { details: err.details } : {})
      }
    });
  }

  // PostgreSQL invalid UUID / input syntax error
  if (err?.code === '22P02') {
    return res.status(400).json({
      error: {
        code: 'INVALID_IDENTIFIER',
        message: 'One or more identifiers or input values have an invalid format.'
      }
    });
  }

  // PostgreSQL numeric value out of range
  if (err?.code === '22003') {
    return res.status(400).json({
      error: {
        code: 'INVALID_VALUE',
        message: 'A numeric value is outside the allowed range.'
      }
    });
  }

  // PostgreSQL unique constraint violation
  if (err?.code === '23505') {
    return res.status(409).json({
      error: {
        code: 'CONFLICT',
        message: 'A conflicting record already exists.'
      }
    });
  }

  // Multer file upload size/count/field errors
  if (err?.code === 'LIMIT_FILE_SIZE') {
    return res.status(413).json({
      error: {
        code: 'FILE_TOO_LARGE',
        message: 'Uploaded document exceeds the maximum allowed size of 5 MB.'
      }
    });
  }

  if (err?.code === 'LIMIT_FILE_COUNT' || err?.code === 'LIMIT_UNEXPECTED_FILE') {
    return res.status(400).json({
      error: {
        code: 'IMAGE_LIMIT_EXCEEDED',
        message: 'Too many files or unexpected upload field. Up to 4 attachments (max 3 images and 1 PDF) are allowed.'
      }
    });
  }

  logger.error({ err: { message: err?.message, code: err?.code }, path: req.originalUrl }, 'Unhandled server error');
  recordRuntimeError({
    method: req.method,
    path: req.originalUrl,
    statusCode: 500,
    code: err?.code || 'INTERNAL_SERVER_ERROR',
    message: err?.message || 'Unexpected server error'
  });
  return res.status(500).json({
    error: {
      code: 'INTERNAL_SERVER_ERROR',
      message: 'An unexpected error occurred. Please try again later.'
    }
  });
}
