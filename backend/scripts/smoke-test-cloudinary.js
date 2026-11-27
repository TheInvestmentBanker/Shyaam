/**
 * Controlled Live Cloudinary Integration Smoke Test
 *
 * Strictly opt-in: performs ZERO network calls or uploads unless invoked with:
 *   node scripts/smoke-test-cloudinary.js --confirm-live-upload
 *
 * Expects Cloudinary credentials in process environment variables ONLY
 * (never persists secrets to disk, never prints keys, secrets, or signed URLs).
 *
 * Uses ONLY in-memory synthetic non-personal test fixtures (JPEG with synthetic
 * EXIF/GPS/XMP metadata, PNG, and a 1-page synthetic PDF), and deletes every
 * uploaded asset at the end of the run (including in error paths).
 */
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import sharp from 'sharp';
import { PDFDocument } from 'pdf-lib';
import { v2 as cloudinary } from 'cloudinary';

import { buildEnvConfig } from '../src/config/env.js';
import {
  deletePrivateDocument,
  getCloudinaryStorageSummary,
  readPrivateDocument,
  storePrivateDocument
} from '../src/services/storageService.js';
import { formatAssistanceRequest } from '../src/utils/mappers.js';
import { evaluateDocumentAccess } from '../src/routes/v1/requests.js';

export function redactCloudinarySecrets(rawText, cloudinaryConfig = {}) {
  let out = String(rawText || '');
  for (const secret of [cloudinaryConfig.apiSecret, cloudinaryConfig.apiKey]) {
    if (secret && String(secret).length >= 4) {
      out = out.split(String(secret)).join('[REDACTED]');
    }
  }
  out = out
    .replace(/cloudinary:\/\/[^@\s]+@/gi, 'cloudinary://[REDACTED]@')
    .replace(/([?&](?:api_key|signature|token|auth)=)[^&\s"']+/gi, '$1[REDACTED]')
    .replace(/(Bearer\s+)[A-Za-z0-9._-]+/gi, '$1[REDACTED]');
  return out.slice(0, 600);
}

export function buildSafeUploadRequestMetadata(cfg, ownerId = 'smoke-test') {
  const cloudName = cfg?.cloudinary?.cloudName || 'unknown';
  const folder = cfg?.cloudinary?.folder || 'shyaam';
  return {
    imageEndpoint: `https://api.cloudinary.com/v1_1/${cloudName}/image/upload`,
    rawEndpoint: `https://api.cloudinary.com/v1_1/${cloudName}/raw/upload`,
    resourceType: 'image',
    deliveryType: 'authenticated',
    accessMode: 'authenticated',
    uploadPreset: cfg?.cloudinary?.uploadPreset || null,
    folder,
    publicIdExample: `${folder}/${ownerId}/<uuid>_master_jpg`,
    signedParameterKeys: [
      'access_mode',
      'format',
      'overwrite',
      'public_id',
      'timestamp',
      'type',
      'unique_filename',
      'upload_preset',
      'use_filename'
    ]
  };
}

/**
 * The cloudinary@2.x Node SDK only parses response bodies for status codes
 * [200, 400, 401, 404, 420, 429, 500] and discards the body/headers on 403.
 * When `storePrivateDocument` fails with 403, this helper captures the actual
 * non-secret `X-Cld-Error` header and JSON error message cleanly.
 */
export async function inspectCloudinary403Response({
  config,
  buffer,
  fetchImpl = fetch
}) {
  const cloudCfg = config.cloudinary;
  const endpoint = `https://api.cloudinary.com/v1_1/${encodeURIComponent(cloudCfg.cloudName)}/image/upload`;
  const publicId = `${cloudCfg.folder || 'shyaam'}/smoke-diag/${Date.now()}_diag`;

  const uploadParams = {
    access_mode: 'authenticated',
    format: 'jpg',
    overwrite: 0,
    public_id: publicId,
    timestamp: Math.floor(Date.now() / 1000),
    type: 'authenticated',
    unique_filename: 0,
    upload_preset: cloudCfg.uploadPreset,
    use_filename: 0
  };
  const signed = cloudinary.utils.sign_request(uploadParams, {
    api_key: cloudCfg.apiKey,
    api_secret: cloudCfg.apiSecret
  });

  const form = new FormData();
  for (const [k, v] of Object.entries(signed)) {
    form.append(k, String(v));
  }
  form.append('file', new Blob([buffer], { type: 'image/jpeg' }), 'diag.jpg');

  const res = await fetchImpl(endpoint, { method: 'POST', body: form });
  const xCldError = res.headers?.get?.('x-cld-error') || null;
  const rawBody = await res.text();
  let parsedError = null;
  try {
    const parsed = JSON.parse(rawBody);
    parsedError = parsed?.error?.message || parsed?.message || null;
  } catch {
    parsedError = null;
  }

  return {
    httpStatus: res.status,
    xCldError: xCldError ? redactCloudinarySecrets(xCldError, cloudCfg) : null,
    cloudinaryErrorMessage: parsedError
      ? redactCloudinarySecrets(parsedError, cloudCfg)
      : rawBody
        ? redactCloudinarySecrets(rawBody, cloudCfg)
        : null
  };
}

export async function createSyntheticFixtures() {
  const xmpPayload = Buffer.from(
    '<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">' +
      '<rdf:Description rdf:about="" xmlns:dc="http://purl.org/dc/elements/1.1/">' +
      '<dc:description>Synthetic Test XMP</dc:description></rdf:Description></rdf:RDF></x:xmpmeta>',
    'utf8'
  );

  const jpegBuffer = await sharp({
    create: {
      width: 1800,
      height: 1200,
      channels: 3,
      background: { r: 235, g: 240, b: 245 }
    }
  })
    .jpeg({ quality: 85 })
    .withMetadata({
      exif: {
        IFD0: { Make: 'SyntheticCam', Model: 'TestModel' },
        GPS: { GPSLatitudeRef: 'N', GPSLatitude: '26/1,55/1,0/1' }
      },
      xmp: xmpPayload
    })
    .toBuffer();

  const pngBuffer = await sharp({
    create: {
      width: 800,
      height: 600,
      channels: 4,
      background: { r: 30, g: 110, b: 90, alpha: 1 }
    }
  })
    .png()
    .toBuffer();

  const pdfDoc = await PDFDocument.create();
  const page = pdfDoc.addPage([400, 600]);
  page.drawText('Shyaam Controlled Smoke Test (Synthetic)', { x: 40, y: 520, size: 12 });
  const pdfBuffer = Buffer.from(await pdfDoc.save());

  return { jpegBuffer, pngBuffer, pdfBuffer };
}

export async function runLiveCloudinarySmokeTest(rawEnv = process.env) {
  const cfg = buildEnvConfig({
    ...rawEnv,
    NODE_ENV: 'development',
    UPLOADS_ENABLED: 'true',
    STORAGE_MODE: 'cloudinary',
    CLOUDINARY_UPLOAD_PRESET: rawEnv.CLOUDINARY_UPLOAD_PRESET || 'shyaam_bills_signed',
    CLOUDINARY_FOLDER: rawEnv.CLOUDINARY_FOLDER || 'shyaam'
  });

  const report = {
    cloudName: cfg.cloudinary.cloudName,
    uploadPreset: cfg.cloudinary.uploadPreset,
    folder: cfg.cloudinary.folder,
    checks: {}
  };

  const createdDocs = [];
  const ownerId = `smoke-test-${Date.now()}`;

  try {
    // 1. Admin Usage API capability check (Media Library User key may be 401/403 — expected & non-fatal)
    const usageSummary = await getCloudinaryStorageSummary({ config: cfg });
    report.checks.adminUsageApi = {
      status: usageSummary.providerUsageAvailable ? 'PASS' : 'LIMITED',
      providerUsageAvailable: usageSummary.providerUsageAvailable,
      limitationReason: usageSummary.limitationReason
    };

    const { jpegBuffer, pngBuffer, pdfBuffer } = await createSyntheticFixtures();
    report.uploadRequest = buildSafeUploadRequestMetadata(cfg, ownerId);

    // 2. Upload synthetic JPEG (master + display WebP + thumbnail WebP)
    let storedJpeg;
    try {
      storedJpeg = await storePrivateDocument({
        ownerId,
        buffer: jpegBuffer,
        originalFilename: 'synthetic_bill.jpg',
        config: cfg
      });
    } catch (uploadErr) {
      let raw403Detail = null;
      if (uploadErr?.cause?.httpCode === 403) {
        try {
          raw403Detail = await inspectCloudinary403Response({ config: cfg, buffer: jpegBuffer });
        } catch {
          raw403Detail = null;
        }
      }
      uploadErr.cause = {
        ...(uploadErr.cause || {}),
        uploadRequest: report.uploadRequest,
        ...(raw403Detail ? { cloudinaryResponse: raw403Detail } : {})
      };
      throw uploadErr;
    }
    createdDocs.push(storedJpeg);
    report.checks.jpegUpload = {
      status: 'PASS',
      provider: storedJpeg.storageProvider,
      resourceType: storedJpeg.cloudinaryResourceType,
      deliveryType: storedJpeg.cloudinaryDeliveryType,
      folderPrefixOk: String(storedJpeg.cloudinaryDisplayKey || '').startsWith(`${cfg.cloudinary.folder}/`),
      width: storedJpeg.width,
      height: storedJpeg.height
    };

    // 3. Retrieve JPEG display/thumbnail/master via signed private download & verify metadata stripped
    const jpegDisplay = await readPrivateDocument({ ...storedJpeg, variant: 'display', config: cfg });
    const jpegThumb = await readPrivateDocument({ ...storedJpeg, variant: 'thumbnail', config: cfg });
    const jpegMaster = await readPrivateDocument({ ...storedJpeg, variant: 'master', config: cfg });

    const dispMeta = await sharp(jpegDisplay.buffer).metadata();
    const thumbMeta = await sharp(jpegThumb.buffer).metadata();
    const mastMeta = await sharp(jpegMaster.buffer).metadata();

    report.checks.jpegRetrievalAndProcessing = {
      status:
        dispMeta.format === 'webp' &&
        dispMeta.width <= 1600 &&
        thumbMeta.format === 'webp' &&
        thumbMeta.width <= 400 &&
        !dispMeta.exif &&
        !dispMeta.xmp &&
        !thumbMeta.exif &&
        !thumbMeta.xmp &&
        !mastMeta.exif &&
        !mastMeta.xmp
          ? 'PASS'
          : 'FAIL',
      displayFormat: dispMeta.format,
      displayWidth: dispMeta.width,
      thumbFormat: thumbMeta.format,
      thumbWidth: thumbMeta.width,
      masterFormat: mastMeta.format,
      exifPresentInAnyVariant: Boolean(dispMeta.exif || thumbMeta.exif || mastMeta.exif),
      xmpPresentInAnyVariant: Boolean(dispMeta.xmp || thumbMeta.xmp || mastMeta.xmp)
    };

    // 4. Upload & retrieve synthetic PNG
    const storedPng = await storePrivateDocument({
      ownerId,
      buffer: pngBuffer,
      originalFilename: 'synthetic_bill.png',
      config: cfg
    });
    createdDocs.push(storedPng);
    const pngDisplay = await readPrivateDocument({ ...storedPng, variant: 'display', config: cfg });
    const pngMaster = await readPrivateDocument({ ...storedPng, variant: 'master', config: cfg });
    report.checks.pngUploadAndRetrieval = {
      status: pngDisplay.mimeType === 'image/webp' && pngMaster.mimeType === 'image/png' ? 'PASS' : 'FAIL',
      displayMime: pngDisplay.mimeType,
      masterMime: pngMaster.mimeType
    };

    // 5. Upload & retrieve synthetic 1-page PDF (raw authenticated)
    const storedPdf = await storePrivateDocument({
      ownerId,
      buffer: pdfBuffer,
      originalFilename: 'synthetic_bill.pdf',
      config: cfg
    });
    createdDocs.push(storedPdf);
    const pdfRead = await readPrivateDocument({ ...storedPdf, config: cfg });
    const pdfBytesMatch = Buffer.compare(pdfRead.buffer, pdfBuffer) === 0;
    report.checks.pdfUploadAndRetrieval = {
      status:
        storedPdf.cloudinaryResourceType === 'raw' &&
        storedPdf.cloudinaryDeliveryType === 'authenticated' &&
        pdfRead.mimeType === 'application/pdf' &&
        pdfBytesMatch
          ? 'PASS'
          : 'FAIL',
      resourceType: storedPdf.cloudinaryResourceType,
      deliveryType: storedPdf.cloudinaryDeliveryType,
      pageCount: storedPdf.pdfPageCount,
      mimeType: pdfRead.mimeType,
      bytesMatch: pdfBytesMatch
    };

    // 6. Verify authorization gating & DTO redaction (no Cloudinary URLs or keys leaked)
    const dto = formatAssistanceRequest(
      {
        id: 'req-smoke',
        beneficiary_id: ownerId,
        institution_name: 'Synthetic Test',
        bill_reference: 'TEST-1234',
        bill_amount: 100,
        outstanding_amount: 100,
        due_date: new Date(Date.now() + 86400_000).toISOString(),
        description: 'Synthetic test',
        city: 'Jaipur',
        state: 'Rajasthan',
        moderation_status: 'APPROVED',
        assistance_status: 'AVAILABLE',
        helper_bill_visibility: true,
        created_at: new Date().toISOString(),
        updated_at: new Date().toISOString()
      },
      {
        viewerId: 'helper-1',
        includeAuthorizedHelperImages: true,
        images: [
          {
            id: 'doc-smoke',
            original_filename: storedJpeg.sanitizedFilename,
            mime_type: storedJpeg.mimeType,
            size_bytes: storedJpeg.sizeBytes,
            attachment_kind: storedJpeg.attachmentKind,
            cloudinary_master_key: storedJpeg.cloudinaryMasterKey,
            cloudinary_display_key: storedJpeg.cloudinaryDisplayKey
          }
        ]
      }
    );
    const serializedDto = JSON.stringify(dto);
    const helperDeniedWhenRevoked =
      evaluateDocumentAccess({
        requestRow: {
          beneficiary_id: ownerId,
          moderation_status: 'APPROVED',
          assistance_status: 'AVAILABLE',
          helper_bill_visibility: false
        },
        user: { id: 'helper-1', is_admin: false }
      }).allowed === false;
    report.checks.authorizationAndRedaction = {
      status:
        !serializedDto.includes('cloudinary') &&
        !serializedDto.includes('res.cloudinary.com') &&
        helperDeniedWhenRevoked
          ? 'PASS'
          : 'FAIL'
    };
  } finally {
    // 7. Always clean up all uploaded test assets and verify deletion
    const cleanupResults = [];
    for (const doc of createdDocs) {
      const destroyRes = await deletePrivateDocument(doc, { config: cfg });
      let postDeleteMissing = false;
      try {
        await readPrivateDocument({ ...doc, config: cfg });
      } catch (err) {
        postDeleteMissing = err?.code === 'DOCUMENT_FILE_MISSING' || err?.statusCode === 404;
      }
      cleanupResults.push({
        kind: doc.attachmentKind,
        destroyResults: destroyRes,
        postDeleteMissing
      });
    }
    report.checks.cleanup = {
      status:
        cleanupResults.length === createdDocs.length &&
        cleanupResults.every(
          (r) =>
            r.postDeleteMissing &&
            Array.isArray(r.destroyResults) &&
            r.destroyResults.every((d) => d.result === 'ok')
        )
          ? 'PASS'
          : 'FAIL',
      items: cleanupResults
    };
  }

  return report;
}

const isDirectExecution =
  process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);

if (isDirectExecution) {
  const confirmed = process.argv.includes('--confirm-live-upload');
  if (!confirmed) {
    console.log(
      JSON.stringify(
        {
          executed: false,
          reason:
            'Live Cloudinary upload skipped. Pass --confirm-live-upload with CLOUDINARY_CLOUD_NAME, CLOUDINARY_API_KEY, and CLOUDINARY_API_SECRET set in your shell environment to run controlled synthetic upload & cleanup.'
        },
        null,
        2
      )
    );
    process.exit(0);
  }

  runLiveCloudinarySmokeTest()
    .then((report) => {
      const allPassed = Object.entries(report.checks).every(
        ([k, v]) => k === 'adminUsageApi' || v.status === 'PASS'
      );
      console.log(JSON.stringify(report, null, 2));
      process.exit(allPassed ? 0 : 1);
    })
    .catch((err) => {
      console.error(
        JSON.stringify(
          {
            executed: true,
            status: 'FAIL',
            code: err?.code || 'ERROR',
            message: err?.message || 'Unexpected error',
            cause: err?.cause || null
          },
          null,
          2
        )
      );
      process.exit(1);
    });
}
