import crypto from 'node:crypto';
import fs from 'node:fs/promises';
import path from 'node:path';
import sharp from 'sharp';
import { PDFDocument } from 'pdf-lib';
import { v2 as defaultCloudinary } from 'cloudinary';
import { env } from '../config/env.js';
import { AppError } from '../utils/appError.js';

export const MAX_ATTACHMENTS_PER_REQUEST = 4;
export const MAX_IMAGES_PER_REQUEST = 3;
export const MAX_PDFS_PER_REQUEST = 1;
export const MAX_PDF_PAGES = 10;
export const MAX_IMAGE_DISPLAY_WIDTH = 1600;
export const MAX_IMAGE_THUMBNAIL_WIDTH = 400;

export const ALLOWED_IMAGE_MIME_TYPES = new Map([
  ['image/jpeg', '.jpg'],
  ['image/png', '.png'],
  ['image/webp', '.webp']
]);

export const ALLOWED_DOCUMENT_MIME_TYPES = new Map([
  ...ALLOWED_IMAGE_MIME_TYPES,
  ['application/pdf', '.pdf']
]);

const VALID_JPEG_MARKERS = new Set([
  0xc0, 0xc1, 0xc2, 0xc3, 0xc4, 0xdb, 0xdd,
  0xe0, 0xe1, 0xe2, 0xe3, 0xe4, 0xe5, 0xe6, 0xe7,
  0xe8, 0xe9, 0xea, 0xeb, 0xec, 0xed, 0xee, 0xef,
  0xfe
]);

/**
 * Inspects file magic bytes and header structure to prevent MIME/extension spoofing.
 * Strictly detects ONLY genuine JPEG, PNG, and WebP images.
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

/**
 * Inspects actual file bytes for a genuine PDF header (`%PDF-1.x` or `%PDF-2.x`).
 */
export function detectPdfMagicBytes(buffer) {
  if (!Buffer.isBuffer(buffer) || buffer.length < 8) return false;
  const header = buffer.subarray(0, 8).toString('ascii');
  if (!header.startsWith('%PDF-')) return false;
  const major = header[5];
  const dot = header[6];
  const minor = header[7];
  return (major === '1' || major === '2') && dot === '.' && minor >= '0' && minor <= '9';
}

/**
 * Detects genuine JPEG, PNG, WebP, or PDF content strictly from magic bytes.
 */
export function detectDocumentMimeFromMagicBytes(buffer) {
  const imageMime = detectMimeFromMagicBytes(buffer);
  if (imageMime) return imageMime;
  if (detectPdfMagicBytes(buffer)) return 'application/pdf';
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

/**
 * Synchronous image-only magic-byte validation preserved for existing image validators/tests.
 */
export function validateDocumentUpload(buffer, originalFilename = 'bill', config = env) {
  if (!buffer || buffer.length === 0) {
    throw new AppError(400, 'EMPTY_FILE', 'Uploaded image file is empty.');
  }
  if (buffer.length > config.maxUploadBytes) {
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

/**
 * Validates and processes a bill image:
 *  - Verifies JPEG/PNG/WebP magic bytes and size <= 5 MB.
 *  - Applies EXIF orientation, strips ALL EXIF/GPS/IPTC/XMP metadata.
 *  - Generates a sanitized master, an optimized WebP display image (<= 1600px width),
 *    and a WebP thumbnail (<= 400px width).
 */
export async function processImageAttachment(buffer, originalFilename = 'bill', config = env) {
  const baseMeta = validateDocumentUpload(buffer, originalFilename, config);

  let decodedMeta;
  let masterBuffer;
  let displayBuffer;
  let thumbnailBuffer;

  try {
    // Rotate according to EXIF orientation and omit .withMetadata() so EXIF/GPS are stripped
    const oriented = sharp(buffer, { failOn: 'error', limitInputPixels: 40_000_000 }).rotate();
    decodedMeta = await oriented.metadata();

    if (!decodedMeta.width || !decodedMeta.height) {
      throw new Error('Image dimensions missing');
    }

    displayBuffer = await sharp(buffer, { failOn: 'error', limitInputPixels: 40_000_000 })
      .rotate()
      .resize({ width: MAX_IMAGE_DISPLAY_WIDTH, withoutEnlargement: true })
      .webp({ quality: 82 })
      .toBuffer();

    thumbnailBuffer = await sharp(buffer, { failOn: 'error', limitInputPixels: 40_000_000 })
      .rotate()
      .resize({ width: MAX_IMAGE_THUMBNAIL_WIDTH, withoutEnlargement: true })
      .webp({ quality: 75 })
      .toBuffer();

    const masterPipeline = sharp(buffer, { failOn: 'error', limitInputPixels: 40_000_000 }).rotate();
    if (baseMeta.mimeType === 'image/png') {
      masterBuffer = await masterPipeline.png({ compressionLevel: 9 }).toBuffer();
    } else if (baseMeta.mimeType === 'image/webp') {
      masterBuffer = await masterPipeline.webp({ quality: 90 }).toBuffer();
    } else {
      masterBuffer = await masterPipeline.jpeg({ quality: 90, mozjpeg: true }).toBuffer();
    }

    // Ensure sanitized master never exceeds PostgreSQL size_bytes limit (5 MB)
    if (masterBuffer.length > config.maxUploadBytes) {
      masterBuffer = displayBuffer;
    }
  } catch (err) {
    if (err instanceof AppError) throw err;
    throw new AppError(
      400,
      'CORRUPTED_IMAGE',
      'Uploaded image is corrupted or could not be decoded safely. Please select a valid JPEG, PNG, or WebP bill image.'
    );
  }

  const sha256Checksum = crypto.createHash('sha256').update(masterBuffer).digest('hex');

  return {
    attachmentKind: 'IMAGE',
    mimeType: 'image/webp',
    masterMimeType: baseMeta.mimeType,
    extension: baseMeta.extension,
    sanitizedFilename: baseMeta.sanitizedFilename,
    sizeBytes: masterBuffer.length,
    displaySizeBytes: displayBuffer.length,
    thumbnailSizeBytes: thumbnailBuffer.length,
    sha256Checksum,
    width: decodedMeta.width,
    height: decodedMeta.height,
    metadataStripped: true,
    masterBuffer,
    displayBuffer,
    thumbnailBuffer
  };
}

/**
 * Validates a bill PDF without converting it to an image:
 *  - Verifies `%PDF-1.x`/`2.x` magic bytes and size <= 5 MB.
 *  - Rejects encrypted/password-protected, malformed, empty, or >10-page PDFs.
 */
export async function validatePdfAttachment(buffer, originalFilename = 'bill.pdf', config = env) {
  if (!buffer || buffer.length === 0) {
    throw new AppError(400, 'EMPTY_FILE', 'Uploaded PDF file is empty.');
  }
  if (buffer.length > config.maxUploadBytes) {
    throw new AppError(413, 'FILE_TOO_LARGE', 'PDF bill must be 5 MB or smaller.');
  }
  if (!detectPdfMagicBytes(buffer)) {
    throw new AppError(
      400,
      'UNSUPPORTED_FILE_TYPE',
      'Uploaded file is not a valid PDF document.'
    );
  }

  let pdfDoc;
  try {
    pdfDoc = await PDFDocument.load(buffer, { ignoreEncryption: false });
  } catch (err) {
    const msg = String(err?.message || '');
    if (err?.name === 'EncryptedPDFError' || /encrypt/i.test(msg)) {
      throw new AppError(
        400,
        'ENCRYPTED_PDF_UNSUPPORTED',
        'Password-protected or encrypted PDFs are not supported. Please upload an unlocked PDF bill.'
      );
    }
    throw new AppError(
      400,
      'MALFORMED_PDF',
      'The uploaded PDF appears malformed or corrupted and could not be verified.'
    );
  }

  if (pdfDoc.isEncrypted) {
    throw new AppError(
      400,
      'ENCRYPTED_PDF_UNSUPPORTED',
      'Password-protected or encrypted PDFs are not supported. Please upload an unlocked PDF bill.'
    );
  }

  const maxPages = config.maxPdfPages || MAX_PDF_PAGES;
  const pageCount = pdfDoc.getPageCount();
  if (!Number.isInteger(pageCount) || pageCount < 1) {
    throw new AppError(
      400,
      'INVALID_PDF_PAGE_COUNT',
      'PDF document contains no readable pages.'
    );
  }
  if (pageCount > maxPages) {
    throw new AppError(
      400,
      'PDF_PAGE_LIMIT_EXCEEDED',
      `PDF document has ${pageCount} pages. Maximum allowed is ${maxPages} pages per bill PDF.`
    );
  }

  const sanitizedFilename = sanitizeUploadFilename(originalFilename, '.pdf');
  const sha256Checksum = crypto.createHash('sha256').update(buffer).digest('hex');

  return {
    attachmentKind: 'PDF',
    mimeType: 'application/pdf',
    masterMimeType: 'application/pdf',
    extension: '.pdf',
    sanitizedFilename,
    sizeBytes: buffer.length,
    sha256Checksum,
    pdfPageCount: pageCount,
    width: null,
    height: null,
    metadataStripped: false,
    pdfBuffer: buffer
  };
}

/**
 * Validates and processes either a genuine JPEG/PNG/WebP image or a PDF document
 * strictly using magic bytes (never client-supplied MIME types or filenames).
 */
export async function validateAndProcessAttachment(buffer, originalFilename = 'bill', config = env) {
  if (!buffer || buffer.length === 0) {
    throw new AppError(400, 'EMPTY_FILE', 'Uploaded file is empty.');
  }
  if (buffer.length > config.maxUploadBytes) {
    throw new AppError(413, 'FILE_TOO_LARGE', 'Each bill attachment must be 5 MB or smaller.');
  }

  const detectedMime = detectDocumentMimeFromMagicBytes(buffer);
  if (!detectedMime || !ALLOWED_DOCUMENT_MIME_TYPES.has(detectedMime)) {
    throw new AppError(
      400,
      'UNSUPPORTED_FILE_TYPE',
      'Only genuine JPEG, PNG, WebP bill images and PDF bill documents (1–10 pages) are accepted.'
    );
  }

  if (detectedMime === 'application/pdf') {
    return validatePdfAttachment(buffer, originalFilename, config);
  }

  return processImageAttachment(buffer, originalFilename, config);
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

export function hasCompleteCloudinaryConfig(cloudinaryConfig) {
  return Boolean(
    cloudinaryConfig &&
      cloudinaryConfig.cloudName &&
      cloudinaryConfig.apiKey &&
      cloudinaryConfig.apiSecret &&
      cloudinaryConfig.uploadPreset &&
      !cloudinaryConfig.cloudName.includes('CHANGE_ME') &&
      !cloudinaryConfig.apiKey.includes('CHANGE_ME') &&
      !cloudinaryConfig.apiSecret.includes('CHANGE_ME') &&
      !cloudinaryConfig.uploadPreset.includes('CHANGE_ME')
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

  if (config.storageMode === 'cloudinary') {
    if (!hasCompleteCloudinaryConfig(config.cloudinary)) {
      throw new AppError(
        503,
        'STORAGE_NOT_CONFIGURED',
        'Cloudinary credentials or upload preset are incomplete; bill uploads cannot be enabled.'
      );
    }
    return;
  }

  throw new AppError(503, 'STORAGE_NOT_CONFIGURED', 'Unsupported document storage configuration.');
}

function getConfiguredCloudinaryClient(config = env, customClient = null) {
  if (customClient) return customClient;
  defaultCloudinary.config({
    cloud_name: config.cloudinary.cloudName,
    api_key: config.cloudinary.apiKey,
    api_secret: config.cloudinary.apiSecret,
    secure: true
  });
  return defaultCloudinary;
}

function uploadBufferToCloudinary(cloudinaryClient, buffer, options) {
  return new Promise((resolve, reject) => {
    const stream = cloudinaryClient.uploader.upload_stream(options, (error, result) => {
      if (error) {
        reject(error);
        return;
      }
      if (!result || !result.public_id) {
        reject(new Error('Cloudinary upload returned an empty response.'));
        return;
      }
      resolve(result);
    });
    stream.end(buffer);
  });
}

async function destroyCloudinaryAsset(cloudinaryClient, { publicId, resourceType = 'image', deliveryType = 'authenticated' }) {
  if (!publicId) return { publicId: null, resourceType, result: 'skipped' };
  try {
    const res = await cloudinaryClient.uploader.destroy(publicId, {
      resource_type: resourceType,
      type: deliveryType,
      invalidate: true
    });
    return { publicId, resourceType, result: res?.result || 'unknown' };
  } catch (err) {
    // Best-effort cleanup so failed deletes do not mask root errors
    return {
      publicId,
      resourceType,
      result: 'error',
      httpCode: err?.http_code || err?.error?.http_code || null
    };
  }
}

async function getS3Client(config = env) {
  const { S3Client } = await import('@aws-sdk/client-s3');
  return new S3Client({
    region: config.oracleS3.region,
    endpoint: config.oracleS3.endpoint,
    forcePathStyle: true,
    credentials: {
      accessKeyId: config.oracleS3.accessKeyId,
      secretAccessKey: config.oracleS3.secretAccessKey
    }
  });
}

async function writeLocalPrivateFile(baseDir, storageKey, buffer) {
  const resolvedBase = path.resolve(baseDir);
  const targetPath = path.resolve(resolvedBase, storageKey);
  if (!targetPath.startsWith(resolvedBase + path.sep)) {
    throw new AppError(400, 'INVALID_STORAGE_KEY', 'Invalid document storage path.');
  }
  await fs.mkdir(path.dirname(targetPath), { recursive: true, mode: 0o700 });
  await fs.writeFile(targetPath, buffer, { mode: 0o600 });
}

export async function storePrivateDocument({
  ownerId,
  buffer,
  originalFilename,
  config = env,
  cloudinaryClient = null
}) {
  assertUploadsEnabled(config);
  const processed = await validateAndProcessAttachment(buffer, originalFilename, config);
  const assetId = crypto.randomUUID();

  if (config.storageMode === 'cloudinary') {
    const client = getConfiguredCloudinaryClient(config, cloudinaryClient);
    const folder = config.cloudinary.folder || 'shyaam';
    const basePrefix = `${folder}/${ownerId}/${assetId}`;
    const uploadedAssets = [];

    try {
      if (processed.attachmentKind === 'PDF') {
        const publicId = `${basePrefix}.pdf`;
        const res = await uploadBufferToCloudinary(client, processed.pdfBuffer, {
          resource_type: 'raw',
          type: 'authenticated',
          access_mode: 'authenticated',
          upload_preset: config.cloudinary.uploadPreset,
          public_id: publicId,
          overwrite: false,
          unique_filename: false,
          use_filename: false
        });
        uploadedAssets.push({ publicId: res.public_id, resourceType: 'raw', deliveryType: 'authenticated' });

        return {
          storageProvider: 'cloudinary',
          storageKey: res.public_id,
          attachmentKind: 'PDF',
          cloudinaryResourceType: 'raw',
          cloudinaryDeliveryType: 'authenticated',
          cloudinaryFormat: 'pdf',
          cloudinaryMasterKey: res.public_id,
          cloudinaryDisplayKey: null,
          cloudinaryThumbnailKey: null,
          ...processed
        };
      }

      const masterFormat = processed.extension.replace(/^\./, '') || 'jpg';
      const masterRes = await uploadBufferToCloudinary(client, processed.masterBuffer, {
        resource_type: 'image',
        type: 'authenticated',
        access_mode: 'authenticated',
        upload_preset: config.cloudinary.uploadPreset,
        public_id: `${basePrefix}_master_${masterFormat}`,
        format: masterFormat,
        overwrite: false,
        unique_filename: false,
        use_filename: false
      });
      uploadedAssets.push({ publicId: masterRes.public_id, resourceType: 'image', deliveryType: 'authenticated' });

      const displayRes = await uploadBufferToCloudinary(client, processed.displayBuffer, {
        resource_type: 'image',
        type: 'authenticated',
        access_mode: 'authenticated',
        upload_preset: config.cloudinary.uploadPreset,
        public_id: `${basePrefix}_display`,
        format: 'webp',
        overwrite: false,
        unique_filename: false,
        use_filename: false
      });
      uploadedAssets.push({ publicId: displayRes.public_id, resourceType: 'image', deliveryType: 'authenticated' });

      const thumbRes = await uploadBufferToCloudinary(client, processed.thumbnailBuffer, {
        resource_type: 'image',
        type: 'authenticated',
        access_mode: 'authenticated',
        upload_preset: config.cloudinary.uploadPreset,
        public_id: `${basePrefix}_thumb`,
        format: 'webp',
        overwrite: false,
        unique_filename: false,
        use_filename: false
      });
      uploadedAssets.push({ publicId: thumbRes.public_id, resourceType: 'image', deliveryType: 'authenticated' });

      return {
        storageProvider: 'cloudinary',
        storageKey: displayRes.public_id,
        attachmentKind: 'IMAGE',
        cloudinaryResourceType: 'image',
        cloudinaryDeliveryType: 'authenticated',
        cloudinaryFormat: 'webp',
        cloudinaryMasterKey: masterRes.public_id,
        cloudinaryDisplayKey: displayRes.public_id,
        cloudinaryThumbnailKey: thumbRes.public_id,
        ...processed
      };
    } catch (err) {
      await Promise.all(uploadedAssets.map((a) => destroyCloudinaryAsset(client, a)));
      if (err instanceof AppError) throw err;
      const uploadErr = new AppError(502, 'STORAGE_UPLOAD_FAILED', 'Failed to store private bill attachment securely.');
      uploadErr.cause = {
        httpCode: err?.http_code || err?.error?.http_code || null,
        message: String(err?.message || err?.error?.message || 'upload_error').slice(0, 200)
      };
      throw uploadErr;
    }
  }

  if (config.storageMode === 'oracle_s3') {
    const { PutObjectCommand, DeleteObjectCommand } = await import('@aws-sdk/client-s3');
    const client = await getS3Client(config);
    const uploadedKeys = [];
    try {
      if (processed.attachmentKind === 'PDF') {
        const storageKey = `${ownerId}/${assetId}.pdf`;
        await client.send(
          new PutObjectCommand({
            Bucket: config.oracleS3.bucket,
            Key: storageKey,
            Body: processed.pdfBuffer,
            ContentType: 'application/pdf',
            Metadata: { sha256: processed.sha256Checksum }
          })
        );
        uploadedKeys.push(storageKey);
        return {
          storageProvider: 'oracle_s3',
          storageKey,
          attachmentKind: 'PDF',
          cloudinaryResourceType: null,
          cloudinaryDeliveryType: null,
          cloudinaryFormat: 'pdf',
          cloudinaryMasterKey: storageKey,
          cloudinaryDisplayKey: null,
          cloudinaryThumbnailKey: null,
          ...processed
        };
      }

      const masterKey = `${ownerId}/${assetId}_master${processed.extension}`;
      const displayKey = `${ownerId}/${assetId}_display.webp`;
      const thumbKey = `${ownerId}/${assetId}_thumb.webp`;

      await client.send(
        new PutObjectCommand({
          Bucket: config.oracleS3.bucket,
          Key: masterKey,
          Body: processed.masterBuffer,
          ContentType: processed.masterMimeType,
          Metadata: { sha256: processed.sha256Checksum }
        })
      );
      uploadedKeys.push(masterKey);

      await client.send(
        new PutObjectCommand({
          Bucket: config.oracleS3.bucket,
          Key: displayKey,
          Body: processed.displayBuffer,
          ContentType: 'image/webp'
        })
      );
      uploadedKeys.push(displayKey);

      await client.send(
        new PutObjectCommand({
          Bucket: config.oracleS3.bucket,
          Key: thumbKey,
          Body: processed.thumbnailBuffer,
          ContentType: 'image/webp'
        })
      );
      uploadedKeys.push(thumbKey);

      return {
        storageProvider: 'oracle_s3',
        storageKey: displayKey,
        attachmentKind: 'IMAGE',
        cloudinaryResourceType: null,
        cloudinaryDeliveryType: null,
        cloudinaryFormat: 'webp',
        cloudinaryMasterKey: masterKey,
        cloudinaryDisplayKey: displayKey,
        cloudinaryThumbnailKey: thumbKey,
        ...processed
      };
    } catch (err) {
      await Promise.all(
        uploadedKeys.map((k) =>
          client.send(new DeleteObjectCommand({ Bucket: config.oracleS3.bucket, Key: k })).catch(() => {})
        )
      );
      throw err;
    }
  }

  // Default: local_private outside webroot with 0700 / 0600 permissions
  if (processed.attachmentKind === 'PDF') {
    const storageKey = `${ownerId}/${assetId}.pdf`;
    await writeLocalPrivateFile(config.localUploadDir, storageKey, processed.pdfBuffer);
    return {
      storageProvider: 'local_private',
      storageKey,
      attachmentKind: 'PDF',
      cloudinaryResourceType: null,
      cloudinaryDeliveryType: null,
      cloudinaryFormat: 'pdf',
      cloudinaryMasterKey: storageKey,
      cloudinaryDisplayKey: null,
      cloudinaryThumbnailKey: null,
      ...processed
    };
  }

  const masterKey = `${ownerId}/${assetId}_master${processed.extension}`;
  const displayKey = `${ownerId}/${assetId}_display.webp`;
  const thumbKey = `${ownerId}/${assetId}_thumb.webp`;
  await writeLocalPrivateFile(config.localUploadDir, masterKey, processed.masterBuffer);
  await writeLocalPrivateFile(config.localUploadDir, displayKey, processed.displayBuffer);
  await writeLocalPrivateFile(config.localUploadDir, thumbKey, processed.thumbnailBuffer);

  return {
    storageProvider: 'local_private',
    storageKey: displayKey,
    attachmentKind: 'IMAGE',
    cloudinaryResourceType: null,
    cloudinaryDeliveryType: null,
    cloudinaryFormat: 'webp',
    cloudinaryMasterKey: masterKey,
    cloudinaryDisplayKey: displayKey,
    cloudinaryThumbnailKey: thumbKey,
    ...processed
  };
}

function selectVariantStorageKey(doc, variant = 'display') {
  const isPdf = doc.attachmentKind === 'PDF' || doc.attachment_kind === 'PDF' || doc.mimeType === 'application/pdf' || doc.mime_type === 'application/pdf';
  if (isPdf) {
    return {
      key: doc.cloudinaryMasterKey || doc.cloudinary_master_key || doc.storageKey || doc.storage_key,
      mimeType: 'application/pdf',
      format: undefined,
      resourceType: doc.cloudinaryResourceType || doc.cloudinary_resource_type || 'raw'
    };
  }

  const masterKey = doc.cloudinaryMasterKey || doc.cloudinary_master_key || null;
  const displayKey = doc.cloudinaryDisplayKey || doc.cloudinary_display_key || doc.storageKey || doc.storage_key;
  const thumbKey = doc.cloudinaryThumbnailKey || doc.cloudinary_thumbnail_key || null;

  if (variant === 'thumbnail' && thumbKey) {
    return { key: thumbKey, mimeType: 'image/webp', format: 'webp', resourceType: 'image' };
  }
  if (variant === 'master' && masterKey) {
    const lowerMaster = masterKey.toLowerCase();
    const [masterMime, masterFmt] = lowerMaster.endsWith('.png') || lowerMaster.endsWith('_png')
      ? ['image/png', 'png']
      : lowerMaster.endsWith('.webp') || lowerMaster.endsWith('_webp')
        ? ['image/webp', 'webp']
        : ['image/jpeg', 'jpg'];
    return { key: masterKey, mimeType: masterMime, format: masterFmt, resourceType: 'image' };
  }

  return {
    key: displayKey,
    mimeType: doc.mimeType || doc.mime_type || 'image/webp',
    format: doc.cloudinaryFormat || doc.cloudinary_format || 'webp',
    resourceType: doc.cloudinaryResourceType || doc.cloudinary_resource_type || 'image'
  };
}

export async function readPrivateDocument({
  storageProvider,
  storageKey,
  attachmentKind,
  mimeType,
  cloudinaryResourceType,
  cloudinaryDeliveryType,
  cloudinaryFormat,
  cloudinaryMasterKey,
  cloudinaryDisplayKey,
  cloudinaryThumbnailKey,
  variant = 'display',
  config = env,
  cloudinaryClient = null,
  fetchImpl = fetch
}) {
  const selected = selectVariantStorageKey(
    {
      storageKey,
      attachmentKind,
      mimeType,
      cloudinaryResourceType,
      cloudinaryFormat,
      cloudinaryMasterKey,
      cloudinaryDisplayKey,
      cloudinaryThumbnailKey
    },
    variant
  );

  if (storageProvider === 'cloudinary') {
    if (!hasCompleteCloudinaryConfig(config.cloudinary)) {
      throw new AppError(503, 'STORAGE_NOT_CONFIGURED', 'Cloudinary storage credentials are unavailable.');
    }
    const client = getConfiguredCloudinaryClient(config, cloudinaryClient);
    const deliveryType = cloudinaryDeliveryType || 'authenticated';
    const expiresAt = Math.floor(Date.now() / 1000) + 120;

    let signedUrl = null;
    if (typeof client.utils?.private_download_url === 'function') {
      signedUrl = client.utils.private_download_url(selected.key, selected.format, {
        resource_type: selected.resourceType,
        type: deliveryType,
        expires_at: expiresAt
      });
    } else if (typeof client.url === 'function') {
      signedUrl = client.url(selected.key, {
        resource_type: selected.resourceType,
        type: deliveryType,
        format: selected.resourceType === 'raw' ? undefined : selected.format,
        sign_url: true,
        secure: true
      });
    }

    if (!signedUrl) {
      throw new AppError(500, 'STORAGE_READ_FAILED', 'Unable to generate authenticated storage signature.');
    }

    const res = await fetchImpl(signedUrl, { method: 'GET' });
    if (res.status === 404) {
      throw new AppError(404, 'DOCUMENT_FILE_MISSING', 'Document file could not be found in private storage.');
    }
    if (res.status === 401 || res.status === 403) {
      const readErr = new AppError(502, 'STORAGE_READ_FAILED', 'Authenticated private storage denied document retrieval.');
      readErr.cause = { httpCode: res.status };
      throw readErr;
    }
    if (!res.ok) {
      const readErr = new AppError(502, 'STORAGE_READ_FAILED', 'Failed to retrieve private document from storage.');
      readErr.cause = { httpCode: res.status };
      throw readErr;
    }
    const arrayBuffer = await res.arrayBuffer();
    const buffer = Buffer.from(arrayBuffer);
    const detectedMime = detectDocumentMimeFromMagicBytes(buffer) || selected.mimeType;
    return { buffer, mimeType: detectedMime };
  }

  if (storageProvider === 'oracle_s3') {
    const { GetObjectCommand } = await import('@aws-sdk/client-s3');
    const client = await getS3Client(config);
    const res = await client.send(
      new GetObjectCommand({
        Bucket: config.oracleS3.bucket,
        Key: selected.key
      })
    );
    const chunks = [];
    for await (const chunk of res.Body) {
      chunks.push(Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk));
    }
    const buffer = Buffer.concat(chunks);
    const detectedMime = detectDocumentMimeFromMagicBytes(buffer) || selected.mimeType;
    return { buffer, mimeType: detectedMime };
  }

  const baseDir = path.resolve(config.localUploadDir);
  const targetPath = path.resolve(baseDir, selected.key);
  if (!targetPath.startsWith(baseDir + path.sep)) {
    throw new AppError(400, 'INVALID_STORAGE_KEY', 'Invalid document path.');
  }
  try {
    const buffer = await fs.readFile(targetPath);
    const detectedMime = detectDocumentMimeFromMagicBytes(buffer) || selected.mimeType;
    return { buffer, mimeType: detectedMime };
  } catch {
    throw new AppError(404, 'DOCUMENT_FILE_MISSING', 'Document file could not be found in private storage.');
  }
}

export async function deletePrivateDocument(
  {
    storageProvider,
    storageKey,
    attachmentKind,
    cloudinaryResourceType,
    cloudinaryDeliveryType,
    cloudinaryMasterKey,
    cloudinaryDisplayKey,
    cloudinaryThumbnailKey
  },
  { config = env, cloudinaryClient = null } = {}
) {
  const keys = [
    ...new Set([storageKey, cloudinaryMasterKey, cloudinaryDisplayKey, cloudinaryThumbnailKey].filter(Boolean))
  ];
  if (keys.length === 0) return;

  if (storageProvider === 'cloudinary') {
    if (!hasCompleteCloudinaryConfig(config.cloudinary)) return [];
    const client = getConfiguredCloudinaryClient(config, cloudinaryClient);
    const resourceType = cloudinaryResourceType || (attachmentKind === 'PDF' ? 'raw' : 'image');
    const deliveryType = cloudinaryDeliveryType || 'authenticated';
    return Promise.all(
      keys.map((publicId) =>
        destroyCloudinaryAsset(client, { publicId, resourceType, deliveryType })
      )
    );
  }

  if (storageProvider === 'oracle_s3') {
    try {
      const { DeleteObjectCommand } = await import('@aws-sdk/client-s3');
      const client = await getS3Client(config);
      await Promise.all(
        keys.map((key) =>
          client.send(new DeleteObjectCommand({ Bucket: config.oracleS3.bucket, Key: key })).catch(() => {})
        )
      );
    } catch {
      // Best-effort deletion
    }
    return;
  }

  const baseDir = path.resolve(config.localUploadDir);
  await Promise.all(
    keys.map(async (key) => {
      const targetPath = path.resolve(baseDir, key);
      if (targetPath.startsWith(baseDir + path.sep)) {
        await fs.unlink(targetPath).catch(() => {});
      }
    })
  );
}

/**
 * Returns non-secret Cloudinary storage configuration status and optional
 * provider usage API summary when credentials permit Admin API calls.
 */
export async function getCloudinaryStorageSummary({ config = env, cloudinaryClient = null } = {}) {
  const credentialsConfigured = hasCompleteCloudinaryConfig(config.cloudinary);
  const summary = {
    uploadsEnabled: Boolean(config.uploadsEnabled),
    storageMode: config.storageMode,
    uploadPreset: config.cloudinary?.uploadPreset || null,
    folder: config.cloudinary?.folder || null,
    cloudNameConfigured: Boolean(config.cloudinary?.cloudName && !config.cloudinary.cloudName.includes('CHANGE_ME')),
    credentialsConfigured,
    providerUsageAvailable: false,
    providerUsage: null,
    limitationReason: null
  };

  if (!credentialsConfigured) {
    summary.limitationReason =
      'Cloudinary credentials are not configured in this backend runtime (Render manages production storage secrets).';
    return summary;
  }

  try {
    const client = getConfiguredCloudinaryClient(config, cloudinaryClient);
    if (typeof client?.api?.usage !== 'function') {
      summary.limitationReason = 'Cloudinary Admin Usage API client method is unavailable.';
      return summary;
    }
    const rawUsage = await client.api.usage();
    summary.providerUsageAvailable = true;
    summary.providerUsage = {
      plan: rawUsage?.plan || null,
      lastUpdated: rawUsage?.last_updated || null,
      storageUsedBytes:
        typeof rawUsage?.storage?.usage === 'number' ? rawUsage.storage.usage : null,
      storageLimitBytes:
        typeof rawUsage?.storage?.limit === 'number' ? rawUsage.storage.limit : null,
      bandwidthUsedBytes:
        typeof rawUsage?.bandwidth?.usage === 'number' ? rawUsage.bandwidth.usage : null,
      bandwidthLimitBytes:
        typeof rawUsage?.bandwidth?.limit === 'number' ? rawUsage.bandwidth.limit : null,
      transformationsUsed:
        typeof rawUsage?.transformations?.usage === 'number' ? rawUsage.transformations.usage : null,
      transformationsLimit:
        typeof rawUsage?.transformations?.limit === 'number' ? rawUsage.transformations.limit : null,
      objectsUsed:
        typeof rawUsage?.objects?.usage === 'number' ? rawUsage.objects.usage : null,
      objectsLimit:
        typeof rawUsage?.objects?.limit === 'number' ? rawUsage.objects.limit : null,
      creditsUsed:
        typeof rawUsage?.credits?.usage === 'number' ? rawUsage.credits.usage : null,
      creditsLimit:
        typeof rawUsage?.credits?.limit === 'number' ? rawUsage.credits.limit : null
    };
    return summary;
  } catch (err) {
    const httpCode = err?.error?.http_code || err?.http_code;
    summary.limitationReason =
      httpCode === 401 || httpCode === 403
        ? 'Cloudinary credentials do not permit the Admin Usage API.'
        : 'Cloudinary Admin Usage API is temporarily unreachable from the backend.';
    return summary;
  }
}

export const INTERNAL_STORAGE_WARNING_PERCENT = 85;

/**
 * Evaluates Shyaam's internal 85% operational warning policy using ONLY real,
 * non-fabricated provider metrics (when permitted) and PostgreSQL app-tracked totals.
 * Never claims an 85% threshold is a guaranteed Cloudinary provider hard quota.
 */
export function evaluateCloudinaryWarningPolicy({
  providerSummary = null,
  appMetrics = null,
  opsThresholds = null,
  warningThresholdPercent = INTERNAL_STORAGE_WARNING_PERCENT
} = {}) {
  const alerts = [];
  const ratioPct = (used, limit) => {
    if (typeof used !== 'number' || typeof limit !== 'number' || limit <= 0) return null;
    return Number(((used / limit) * 100).toFixed(2));
  };

  const usage = providerSummary?.providerUsageAvailable ? providerSummary.providerUsage : null;
  if (usage) {
    const providerChecks = [
      { metric: 'provider_storage', used: usage.storageUsedBytes, limit: usage.storageLimitBytes },
      { metric: 'provider_bandwidth', used: usage.bandwidthUsedBytes, limit: usage.bandwidthLimitBytes },
      { metric: 'provider_transformations', used: usage.transformationsUsed, limit: usage.transformationsLimit },
      { metric: 'provider_objects', used: usage.objectsUsed, limit: usage.objectsLimit },
      { metric: 'provider_credits', used: usage.creditsUsed, limit: usage.creditsLimit }
    ];
    for (const check of providerChecks) {
      const pct = ratioPct(check.used, check.limit);
      if (pct !== null && pct >= warningThresholdPercent) {
        alerts.push({
          source: 'cloudinary_usage_api',
          metric: check.metric,
          utilizationPercent: pct,
          thresholdPercent: warningThresholdPercent,
          message: `Internal ${warningThresholdPercent}% warning policy triggered for ${check.metric} (${pct}%).`
        });
      }
    }
  }

  if (appMetrics && opsThresholds) {
    const trackedMb = (Number(appMetrics.totalTrackedBytes || 0)) / (1024 * 1024);
    const storageMbWarn = Number(opsThresholds.storageUsedMbWarning || 0);
    const storagePct = ratioPct(trackedMb, storageMbWarn);
    if (storagePct !== null && storagePct >= warningThresholdPercent) {
      alerts.push({
        source: 'postgres_tracked_documents',
        metric: 'tracked_storage_mb',
        utilizationPercent: storagePct,
        thresholdPercent: warningThresholdPercent,
        message: `Tracked PostgreSQL attachment size reached ${storagePct}% of internal threshold (${storageMbWarn} MB).`
      });
    }

    const totalObjects = Number(appMetrics.totalFiles ?? 0);
    const objectsWarn = Number(opsThresholds.storageObjectsWarning || 0);
    const objectsPct = ratioPct(totalObjects, objectsWarn);
    if (objectsPct !== null && objectsPct >= warningThresholdPercent) {
      alerts.push({
        source: 'postgres_tracked_documents',
        metric: 'tracked_objects',
        utilizationPercent: objectsPct,
        thresholdPercent: warningThresholdPercent,
        message: `Tracked PostgreSQL attachment count reached ${objectsPct}% of internal threshold (${objectsWarn}).`
      });
    }
  }

  return {
    thresholdPercent: warningThresholdPercent,
    isInternalPolicyOnly: true,
    providerUsageAvailable: Boolean(providerSummary?.providerUsageAvailable),
    alerts,
    policyNote:
      '85% is an internal Shyaam operational warning threshold only, not a guaranteed Cloudinary provider quota. Do not fabricate metrics or auto-upgrade billing.'
  };
}
