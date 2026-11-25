import crypto from 'node:crypto';
import fs from 'node:fs/promises';
import path from 'node:path';
import { env } from '../config/env.js';
import { AppError } from '../utils/appError.js';

export const MAX_IMAGES_PER_REQUEST = 7;
export const ALLOWED_IMAGE_MIME_TYPES = new Map([
  ['image/jpeg', '.jpg'],
  ['image/png', '.png'],
  ['image/webp', '.webp']
]);

const VALID_JPEG_MARKERS = new Set([
  0xc0, 0xc1, 0xc2, 0xc3, 0xc4, 0xdb, 0xdd,
  0xe0, 0xe1, 0xe2, 0xe3, 0xe4, 0xe5, 0xe6, 0xe7,
  0xe8, 0xe9, 0xea, 0xeb, 0xec, 0xed, 0xee, 0xef,
  0xfe
]);

/**
 * Inspects file magic bytes and header structure to prevent MIME/extension spoofing.
 * Strictly allows ONLY JPEG, PNG, and WebP images (blocks PDF, video, scripts, archives).
 */
export function detectMimeFromMagicBytes(buffer) {
  if (!Buffer.isBuffer(buffer) || buffer.length < 16) return null;

  // JPEG: FF D8 FF followed by a valid JPEG segment marker
  if (
    buffer[0] === 0xff &&
    buffer[1] === 0xd8 &&
    buffer[2] === 0xff &&
    VALID_JPEG_MARKERS.has(buffer[3])
  ) {
    return 'image/jpeg';
  }

  // PNG: 8-byte signature + IHDR chunk header at bytes 12..15
  if (
    buffer[0] === 0x89 && buffer[1] === 0x50 && buffer[2] === 0x4e && buffer[3] === 0x47 &&
    buffer[4] === 0x0d && buffer[5] === 0x0a && buffer[6] === 0x1a && buffer[7] === 0x0a &&
    buffer.subarray(12, 16).toString('ascii') === 'IHDR'
  ) {
    return 'image/png';
  }

  // WebP: RIFF....WEBP followed by VP8 / VP8L / VP8X chunk marker
  if (
    buffer.subarray(0, 4).toString('ascii') === 'RIFF' &&
    buffer.subarray(8, 12).toString('ascii') === 'WEBP'
  ) {
    const chunk = buffer.subarray(12, 16).toString('ascii');
    if (chunk === 'VP8 ' || chunk === 'VP8L' || chunk === 'VP8X') {
      return 'image/webp';
    }
  }

  return null;
}

export function sanitizeUploadFilename(originalFilename = 'bill', ext = '.jpg') {
  const normalized = String(originalFilename || 'bill').replace(/\\/g, '/');
  const base = path.basename(normalized)
    .replace(/[^a-zA-Z0-9._-]/g, '_')
    .replace(/^\.+/, '')
    .slice(0, 100);
  if (!base || base === '_') return `bill${ext}`;
  return base.toLowerCase().endsWith(ext) ? base : `${base.replace(/\.[^.]+$/, '')}${ext}`;
}

export function validateDocumentUpload(buffer, originalFilename = 'bill') {
  if (!buffer || buffer.length === 0) {
    throw new AppError(400, 'EMPTY_FILE', 'Uploaded image file is empty.');
  }
  if (buffer.length > env.maxUploadBytes) {
    throw new AppError(413, 'FILE_TOO_LARGE', 'Each bill image must be 5 MB or smaller.');
  }
  const detectedMime = detectMimeFromMagicBytes(buffer);
  if (!detectedMime || !ALLOWED_IMAGE_MIME_TYPES.has(detectedMime)) {
    throw new AppError(
      400,
      'UNSUPPORTED_FILE_TYPE',
      'Only genuine JPEG, PNG, or WebP bill images are accepted. Videos and other file types are not permitted.'
    );
  }
  const ext = ALLOWED_IMAGE_MIME_TYPES.get(detectedMime);
  const sanitizedName = sanitizeUploadFilename(originalFilename, ext);
  const sha256Checksum = crypto.createHash('sha256').update(buffer).digest('hex');

  return {
    mimeType: detectedMime,
    extension: ext,
    sanitizedFilename: sanitizedName,
    sizeBytes: buffer.length,
    sha256Checksum
  };
}

function hasCompleteOracleS3Config(s3Config) {
  return Boolean(
    s3Config &&
      s3Config.endpoint &&
      s3Config.region &&
      s3Config.bucket &&
      s3Config.accessKeyId &&
      s3Config.secretAccessKey &&
      !s3Config.endpoint.includes('CHANGE_ME') &&
      !s3Config.accessKeyId.includes('CHANGE_ME') &&
      !s3Config.secretAccessKey.includes('CHANGE_ME')
  );
}

/**
 * Enforces document upload safety before any file write or DB transaction occurs.
 * Real document uploads remain disabled by default, and local_private disk storage
 * is blocked on Render/ephemeral hosts.
 */
export function assertUploadsEnabled(config = env) {
  if (!config.uploadsEnabled || config.storageMode === 'disabled') {
    throw new AppError(
      503,
      'UPLOADS_DISABLED',
      'Bill document uploads are currently disabled until approved persistent private storage is configured.'
    );
  }

  if (config.storageMode === 'local_private') {
    if (config.isRender || (config.isProd && !config.allowLocalPrivateInProd)) {
      throw new AppError(
        503,
        'EPHEMERAL_STORAGE_BLOCKED',
        'Local disk document storage is disabled in this environment because container storage is not persistent.'
      );
    }
    return;
  }

  if (config.storageMode === 'oracle_s3') {
    if (!hasCompleteOracleS3Config(config.oracleS3)) {
      throw new AppError(
        503,
        'STORAGE_NOT_CONFIGURED',
        'Object storage credentials are incomplete; bill uploads cannot be enabled.'
      );
    }
    return;
  }

  throw new AppError(503, 'STORAGE_NOT_CONFIGURED', 'Unsupported document storage configuration.');
}

async function getS3Client() {
  const { S3Client } = await import('@aws-sdk/client-s3');
  return new S3Client({
    region: env.oracleS3.region,
    endpoint: env.oracleS3.endpoint,
    forcePathStyle: true,
    credentials: {
      accessKeyId: env.oracleS3.accessKeyId,
      secretAccessKey: env.oracleS3.secretAccessKey
    }
  });
}

export async function storePrivateDocument({ ownerId, buffer, originalFilename }) {
  assertUploadsEnabled();
  const meta = validateDocumentUpload(buffer, originalFilename);
  const storageKey = `${ownerId}/${crypto.randomUUID()}${meta.extension}`;

  if (env.storageMode === 'oracle_s3') {
    const { PutObjectCommand } = await import('@aws-sdk/client-s3');
    const client = await getS3Client();
    await client.send(
      new PutObjectCommand({
        Bucket: env.oracleS3.bucket,
        Key: storageKey,
        Body: buffer,
        ContentType: meta.mimeType,
        Metadata: { sha256: meta.sha256Checksum }
      })
    );
    return {
      storageProvider: 'oracle_s3',
      storageKey,
      ...meta
    };
  }

  // Default: local_private outside webroot with 0700 / 0600 permissions
  const baseDir = path.resolve(env.localUploadDir);
  const targetPath = path.resolve(baseDir, storageKey);
  if (!targetPath.startsWith(baseDir + path.sep)) {
    throw new AppError(400, 'INVALID_STORAGE_KEY', 'Invalid document storage path.');
  }
  await fs.mkdir(path.dirname(targetPath), { recursive: true, mode: 0o700 });
  await fs.writeFile(targetPath, buffer, { mode: 0o600 });

  return {
    storageProvider: 'local_private',
    storageKey,
    ...meta
  };
}

export async function readPrivateDocument({ storageProvider, storageKey }) {
  if (storageProvider === 'oracle_s3') {
    const { GetObjectCommand } = await import('@aws-sdk/client-s3');
    const client = await getS3Client();
    const res = await client.send(
      new GetObjectCommand({
        Bucket: env.oracleS3.bucket,
        Key: storageKey
      })
    );
    const chunks = [];
    for await (const chunk of res.Body) {
      chunks.push(Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk));
    }
    return Buffer.concat(chunks);
  }

  const baseDir = path.resolve(env.localUploadDir);
  const targetPath = path.resolve(baseDir, storageKey);
  if (!targetPath.startsWith(baseDir + path.sep)) {
    throw new AppError(400, 'INVALID_STORAGE_KEY', 'Invalid document path.');
  }
  try {
    return await fs.readFile(targetPath);
  } catch {
    throw new AppError(404, 'DOCUMENT_FILE_MISSING', 'Document file could not be found in private storage.');
  }
}

export async function deletePrivateDocument({ storageProvider, storageKey }) {
  if (storageProvider === 'oracle_s3') {
    try {
      const { DeleteObjectCommand } = await import('@aws-sdk/client-s3');
      const client = await getS3Client();
      await client.send(
        new DeleteObjectCommand({
          Bucket: env.oracleS3.bucket,
          Key: storageKey
        })
      );
    } catch {
      // Best-effort deletion
    }
    return;
  }

  const baseDir = path.resolve(env.localUploadDir);
  const targetPath = path.resolve(baseDir, storageKey);
  if (targetPath.startsWith(baseDir + path.sep)) {
    await fs.unlink(targetPath).catch(() => {});
  }
}
