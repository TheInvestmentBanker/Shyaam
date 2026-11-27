try {
  await import('dotenv/config');
} catch {
  // Environment variables may be provided directly by Render/systemd/Docker/test runner
}

const DEV_DATABASE_URL = 'postgresql://localhost:5432/shyaam_dev';
const DEV_JWT_ACCESS_SECRET = 'dev-only-access-secret-not-for-prod';
const DEV_JWT_REFRESH_SECRET = 'dev-only-refresh-secret-not-for-prod';
const ALLOWED_STORAGE_MODES = new Set(['disabled', 'local_private', 'oracle_s3', 'cloudinary']);
const MIN_PROD_JWT_SECRET_LENGTH = 32;
const MIN_PROD_JWT_UNIQUE_CHARS = 8;
const DEFAULT_CLOUDINARY_UPLOAD_PRESET = 'shyaam_bills_signed';
const DEFAULT_CLOUDINARY_FOLDER = 'shyaam';

function parseCloudinaryUrl(rawUrl) {
  const trimmed = (rawUrl || '').trim();
  if (!trimmed) return null;
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol !== 'cloudinary:') return null;
    return {
      cloudName: decodeURIComponent(parsed.hostname || ''),
      apiKey: decodeURIComponent(parsed.username || ''),
      apiSecret: decodeURIComponent(parsed.password || '')
    };
  } catch {
    return null;
  }
}

function parseBoundedInt(rawValue, defaultValue, { min, max, name }) {
  if (rawValue === undefined || rawValue === null || String(rawValue).trim() === '') {
    return defaultValue;
  }
  const parsed = Number(rawValue);
  if (!Number.isInteger(parsed) || parsed < min || parsed > max) {
    throw new Error(`Invalid integer environment variable ${name}: expected integer between ${min} and ${max}.`);
  }
  return parsed;
}

function isValidPostgresUrl(urlString) {
  try {
    const parsed = new URL(urlString);
    return (parsed.protocol === 'postgres:' || parsed.protocol === 'postgresql:') && Boolean(parsed.hostname);
  } catch {
    return false;
  }
}

function isPlaceholder(value) {
  return !value || value.includes('CHANGE_ME');
}

function isWeakJwtSecret(secret) {
  if (!secret || secret.length < MIN_PROD_JWT_SECRET_LENGTH) return true;
  if (new Set(secret).size < MIN_PROD_JWT_UNIQUE_CHARS) return true;
  return false;
}

function inferDefaultSsl(databaseUrl) {
  if (!databaseUrl) return false;
  try {
    const parsed = new URL(databaseUrl);
    if (parsed.hostname.endsWith('.neon.tech')) return true;
    const sslMode = (parsed.searchParams.get('sslmode') || '').toLowerCase();
    return ['require', 'verify-ca', 'verify-full'].includes(sslMode);
  } catch {
    return false;
  }
}

/**
 * Pure configuration builder and validator.
 * Fails closed in production for missing, placeholder, weak, or duplicate secrets and missing DB credentials.
 */
export function buildEnvConfig(rawEnv = process.env) {
  const nodeEnv = (rawEnv.NODE_ENV || 'development').trim();
  const isProd = nodeEnv === 'production';
  const isRender = rawEnv.RENDER === 'true' || Boolean(rawEnv.RENDER_SERVICE_ID);
  const errors = [];

  const rawDatabaseUrl = (rawEnv.DATABASE_URL || '').trim();
  const rawDirectDatabaseUrl = (rawEnv.DIRECT_DATABASE_URL || '').trim();
  const rawJwtAccessSecret = (rawEnv.JWT_ACCESS_SECRET || '').trim();
  const rawJwtRefreshSecret = (rawEnv.JWT_REFRESH_SECRET || '').trim();

  let databaseUrl;
  let jwtAccessSecret;
  let jwtRefreshSecret;

  if (isProd) {
    if (!rawDatabaseUrl || isPlaceholder(rawDatabaseUrl) || rawDatabaseUrl === DEV_DATABASE_URL) {
      errors.push('DATABASE_URL must be explicitly provided in production and cannot use a placeholder or dev fallback.');
    } else if (!isValidPostgresUrl(rawDatabaseUrl)) {
      errors.push('DATABASE_URL must be a valid postgres:// or postgresql:// connection URI.');
    }

    if (
      !rawJwtAccessSecret ||
      isPlaceholder(rawJwtAccessSecret) ||
      rawJwtAccessSecret === DEV_JWT_ACCESS_SECRET
    ) {
      errors.push('JWT_ACCESS_SECRET must be explicitly provided in production and cannot use a dev fallback.');
    } else if (isWeakJwtSecret(rawJwtAccessSecret)) {
      errors.push(
        `JWT_ACCESS_SECRET must be at least ${MIN_PROD_JWT_SECRET_LENGTH} characters with sufficient entropy in production.`
      );
    }

    if (
      !rawJwtRefreshSecret ||
      isPlaceholder(rawJwtRefreshSecret) ||
      rawJwtRefreshSecret === DEV_JWT_REFRESH_SECRET
    ) {
      errors.push('JWT_REFRESH_SECRET must be explicitly provided in production and cannot use a dev fallback.');
    } else if (isWeakJwtSecret(rawJwtRefreshSecret)) {
      errors.push(
        `JWT_REFRESH_SECRET must be at least ${MIN_PROD_JWT_SECRET_LENGTH} characters with sufficient entropy in production.`
      );
    }

    if (rawJwtAccessSecret && rawJwtRefreshSecret && rawJwtAccessSecret === rawJwtRefreshSecret) {
      errors.push('JWT_ACCESS_SECRET and JWT_REFRESH_SECRET must be different values in production.');
    }

    databaseUrl = rawDatabaseUrl;
    jwtAccessSecret = rawJwtAccessSecret;
    jwtRefreshSecret = rawJwtRefreshSecret;
  } else {
    databaseUrl = rawDatabaseUrl || DEV_DATABASE_URL;
    if (!isValidPostgresUrl(databaseUrl)) {
      errors.push('DATABASE_URL must be a valid postgres:// or postgresql:// connection URI.');
    }
    jwtAccessSecret = rawJwtAccessSecret || DEV_JWT_ACCESS_SECRET;
    jwtRefreshSecret = rawJwtRefreshSecret || DEV_JWT_REFRESH_SECRET;
  }

  if (rawDirectDatabaseUrl) {
    if (isPlaceholder(rawDirectDatabaseUrl) || !isValidPostgresUrl(rawDirectDatabaseUrl)) {
      errors.push('DIRECT_DATABASE_URL must be a valid postgres:// or postgresql:// connection URI.');
    }
  }

  const uploadsEnabled = rawEnv.UPLOADS_ENABLED === 'true';
  const allowLocalPrivateInProd = rawEnv.ALLOW_LOCAL_PRIVATE_STORAGE_IN_PROD === 'true';
  const defaultStorageMode = uploadsEnabled ? 'local_private' : 'disabled';
  const storageMode = (rawEnv.STORAGE_MODE || defaultStorageMode).trim();

  if (!ALLOWED_STORAGE_MODES.has(storageMode)) {
    errors.push(
      `Unsupported STORAGE_MODE "${storageMode}". Allowed values: disabled, local_private, oracle_s3, cloudinary.`
    );
  }

  const oracleS3 = {
    endpoint: (rawEnv.ORACLE_S3_ENDPOINT || '').trim(),
    region: (rawEnv.ORACLE_S3_REGION || '').trim(),
    bucket: (rawEnv.ORACLE_S3_BUCKET || '').trim(),
    accessKeyId: (rawEnv.ORACLE_S3_ACCESS_KEY_ID || '').trim(),
    secretAccessKey: (rawEnv.ORACLE_S3_SECRET_ACCESS_KEY || '').trim()
  };

  const parsedCloudinaryUrl = parseCloudinaryUrl(rawEnv.CLOUDINARY_URL);
  if (rawEnv.CLOUDINARY_URL && !parsedCloudinaryUrl) {
    errors.push('CLOUDINARY_URL must be a valid cloudinary://<api_key>:<api_secret>@<cloud_name> URI.');
  }
  const cloudinary = {
    cloudName: (rawEnv.CLOUDINARY_CLOUD_NAME || parsedCloudinaryUrl?.cloudName || '').trim(),
    apiKey: (rawEnv.CLOUDINARY_API_KEY || parsedCloudinaryUrl?.apiKey || '').trim(),
    apiSecret: (rawEnv.CLOUDINARY_API_SECRET || parsedCloudinaryUrl?.apiSecret || '').trim(),
    uploadPreset: (rawEnv.CLOUDINARY_UPLOAD_PRESET || DEFAULT_CLOUDINARY_UPLOAD_PRESET).trim(),
    folder: (rawEnv.CLOUDINARY_FOLDER || DEFAULT_CLOUDINARY_FOLDER).trim().replace(/^\/+|\/+$/g, '') || DEFAULT_CLOUDINARY_FOLDER
  };

  if (uploadsEnabled) {
    if (storageMode === 'disabled') {
      errors.push('UPLOADS_ENABLED=true cannot be combined with STORAGE_MODE=disabled.');
    } else if (storageMode === 'local_private') {
      if (isRender) {
        errors.push(
          'STORAGE_MODE=local_private is prohibited on Render because container disks are ephemeral and cannot store persistent bills.'
        );
      } else if (isProd && !allowLocalPrivateInProd) {
        errors.push(
          'STORAGE_MODE=local_private is blocked in production by default (set ALLOW_LOCAL_PRIVATE_STORAGE_IN_PROD=true only on a dedicated persistent host).'
        );
      }
    } else if (storageMode === 'oracle_s3') {
      const missingS3 = Object.entries(oracleS3)
        .filter(([, val]) => isPlaceholder(val))
        .map(([key]) => key);
      if (missingS3.length > 0) {
        errors.push(
          `STORAGE_MODE=oracle_s3 requires approved object storage credentials (missing: ${missingS3.join(', ')}).`
        );
      }
    } else if (storageMode === 'cloudinary') {
      const missingCloudinary = [
        ['CLOUDINARY_CLOUD_NAME', cloudinary.cloudName],
        ['CLOUDINARY_API_KEY', cloudinary.apiKey],
        ['CLOUDINARY_API_SECRET', cloudinary.apiSecret],
        ['CLOUDINARY_UPLOAD_PRESET', cloudinary.uploadPreset]
      ]
        .filter(([, val]) => isPlaceholder(val))
        .map(([key]) => key);
      if (missingCloudinary.length > 0) {
        errors.push(
          `STORAGE_MODE=cloudinary requires Cloudinary credentials and signed upload preset (missing: ${missingCloudinary.join(', ')}).`
        );
      }
    }
  }

  if (errors.length > 0) {
    throw new Error(`Invalid backend environment configuration:\n - ${errors.join('\n - ')}`);
  }

  const explicitDbSsl =
    rawEnv.DB_SSL !== undefined && String(rawEnv.DB_SSL).trim() !== ''
      ? String(rawEnv.DB_SSL).trim().toLowerCase() === 'true'
      : null;
  const dbSsl = explicitDbSsl !== null ? explicitDbSsl : inferDefaultSsl(databaseUrl);

  return {
    nodeEnv,
    isProd,
    isRender,
    port: parseBoundedInt(rawEnv.PORT, 4000, { min: 1, max: 65535, name: 'PORT' }),
    host: (rawEnv.HOST || (isRender ? '0.0.0.0' : '127.0.0.1')).trim(),
    trustProxy: parseBoundedInt(rawEnv.TRUST_PROXY, 1, { min: 0, max: 10, name: 'TRUST_PROXY' }),
    databaseUrl,
    directDatabaseUrl: rawDirectDatabaseUrl,
    dbSsl,
    dbPoolMax: parseBoundedInt(rawEnv.DB_POOL_MAX, 5, { min: 1, max: 50, name: 'DB_POOL_MAX' }),
    dbConnectionTimeoutMs: parseBoundedInt(rawEnv.DB_CONNECT_TIMEOUT_MS, 15000, {
      min: 1000,
      max: 60000,
      name: 'DB_CONNECT_TIMEOUT_MS'
    }),
    dbIdleTimeoutMs: parseBoundedInt(rawEnv.DB_IDLE_TIMEOUT_MS, 30000, {
      min: 1000,
      max: 300000,
      name: 'DB_IDLE_TIMEOUT_MS'
    }),
    jwtAccessSecret,
    jwtRefreshSecret,
    jwtAccessExpiresIn: (rawEnv.JWT_ACCESS_EXPIRES_IN || '15m').trim(),
    jwtRefreshExpiresDays: parseBoundedInt(rawEnv.JWT_REFRESH_EXPIRES_DAYS, 30, {
      min: 1,
      max: 365,
      name: 'JWT_REFRESH_EXPIRES_DAYS'
    }),
    corsOrigins: (rawEnv.CORS_ORIGINS || '').split(',').map((s) => s.trim()).filter(Boolean),
    uploadsEnabled,
    allowLocalPrivateInProd,
    storageMode,
    localUploadDir: (rawEnv.LOCAL_UPLOAD_DIR || './private_uploads').trim(),
    maxUploadBytes: parseBoundedInt(rawEnv.MAX_UPLOAD_BYTES, 5 * 1024 * 1024, {
      min: 1024,
      max: 5 * 1024 * 1024,
      name: 'MAX_UPLOAD_BYTES'
    }),
    maxAttachmentsPerRequest: parseBoundedInt(rawEnv.MAX_ATTACHMENTS_PER_REQUEST, 4, {
      min: 1,
      max: 4,
      name: 'MAX_ATTACHMENTS_PER_REQUEST'
    }),
    maxImagesPerRequest: parseBoundedInt(rawEnv.MAX_IMAGES_PER_REQUEST, 3, {
      min: 1,
      max: 3,
      name: 'MAX_IMAGES_PER_REQUEST'
    }),
    maxPdfsPerRequest: parseBoundedInt(rawEnv.MAX_PDFS_PER_REQUEST, 1, {
      min: 1,
      max: 1,
      name: 'MAX_PDFS_PER_REQUEST'
    }),
    maxPdfPages: parseBoundedInt(rawEnv.MAX_PDF_PAGES, 10, {
      min: 1,
      max: 10,
      name: 'MAX_PDF_PAGES'
    }),
    oracleS3,
    cloudinary,
    admob: {
      rewardedBoostEnabled: rawEnv.ADMOB_REWARDED_BOOST_ENABLED === 'true',
      liveAdsEnabled: rawEnv.ADMOB_LIVE_ADS_ENABLED === 'true',
      rewardedAdUnitId: (rawEnv.ADMOB_REWARDED_AD_UNIT_ID || 'ca-app-pub-4484848805785455/7846374342').trim(),
      ssvKeysUrl: (rawEnv.ADMOB_SSV_KEYS_URL || 'https://gstatic.com/admob/reward/verifier-keys.json').trim(),
      skipSignatureInTest: !isProd && rawEnv.ADMOB_SSV_SKIP_SIGNATURE_IN_TEST === 'true'
    },
    fcmServiceAccountPath: (rawEnv.FCM_SERVICE_ACCOUNT_PATH || '').trim(),
    logLevel: (rawEnv.LOG_LEVEL || 'info').trim()
  };
}

export const env = buildEnvConfig(process.env);
