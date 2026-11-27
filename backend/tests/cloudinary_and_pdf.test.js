import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { PassThrough } from 'node:stream';
import sharp from 'sharp';
import { PDFDocument } from 'pdf-lib';

import { buildEnvConfig } from '../src/config/env.js';
import {
  assertUploadsEnabled,
  detectDocumentMimeFromMagicBytes,
  detectMimeFromMagicBytes,
  detectPdfMagicBytes,
  processImageAttachment,
  validatePdfAttachment,
  validateAndProcessAttachment,
  storePrivateDocument,
  readPrivateDocument,
  deletePrivateDocument
} from '../src/services/storageService.js';
import {
  evaluateAttachmentQuota,
  handleAttachmentUploads
} from '../src/routes/v1/requests.js';
import { formatAssistanceRequest } from '../src/utils/mappers.js';

function createMockCloudinary({ failOnCallIndex = null } = {}) {
  const uploads = [];
  const destroys = [];
  const signedDownloads = [];
  let callCounter = 0;

  const client = {
    uploader: {
      upload_stream(options, callback) {
        const chunks = [];
        const stream = new PassThrough();
        stream.on('data', (chunk) => chunks.push(chunk));
        stream.on('finish', () => {
          callCounter += 1;
          if (failOnCallIndex !== null && callCounter === failOnCallIndex) {
            callback(new Error('Simulated Cloudinary upload failure'));
            return;
          }
          const buffer = Buffer.concat(chunks);
          uploads.push({ options, buffer });
          callback(null, {
            public_id: options.public_id,
            resource_type: options.resource_type,
            type: options.type,
            format: options.format || 'pdf',
            bytes: buffer.length,
            secure_url: `https://res.cloudinary.com/mock/${options.public_id}`
          });
        });
        return stream;
      },
      async destroy(publicId, options) {
        destroys.push({ publicId, options });
        return { result: 'ok' };
      }
    },
    utils: {
      private_download_url(publicId, format, options) {
        const url = `https://api.cloudinary.com/v1_1/mock/${options.resource_type}/download?public_id=${encodeURIComponent(publicId)}&type=${options.type}&format=${encodeURIComponent(format || '')}&expires_at=${options.expires_at}`;
        signedDownloads.push({ publicId, format, options, url });
        return url;
      }
    }
  };

  return { client, uploads, destroys, signedDownloads };
}

function buildCloudinaryTestConfig(overrides = {}) {
  return buildEnvConfig({
    NODE_ENV: 'development',
    UPLOADS_ENABLED: 'true',
    STORAGE_MODE: 'cloudinary',
    CLOUDINARY_CLOUD_NAME: 'mock-cloud',
    CLOUDINARY_API_KEY: '111111111111111',
    CLOUDINARY_API_SECRET: 'mock-secret-value-for-unit-tests',
    CLOUDINARY_UPLOAD_PRESET: 'shyaam_bills_signed',
    CLOUDINARY_FOLDER: 'shyaam/bills',
    ...overrides
  });
}

async function createSamplePdfBuffer(pageCount = 1) {
  const doc = await PDFDocument.create();
  for (let i = 0; i < pageCount; i += 1) {
    doc.addPage([400, 600]);
  }
  return Buffer.from(await doc.save());
}

test('Cloudinary configuration validation preserves disabled default and fails closed on missing/invalid credentials', () => {
  // Default config keeps uploads disabled
  const defaultCfg = buildEnvConfig({ NODE_ENV: 'development' });
  assert.equal(defaultCfg.uploadsEnabled, false);
  assert.equal(defaultCfg.storageMode, 'disabled');
  assert.throws(() => assertUploadsEnabled(defaultCfg), /UPLOADS_DISABLED|currently disabled/);

  // STORAGE_MODE=cloudinary with UPLOADS_ENABLED=true fails closed when credentials are missing
  assert.throws(
    () =>
      buildEnvConfig({
        NODE_ENV: 'production',
        RENDER: 'true',
        DATABASE_URL: 'postgresql://user:pass@ep-demo-pooler.ap-southeast-1.aws.neon.tech/neondb?sslmode=require',
        JWT_ACCESS_SECRET: 'a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90',
        JWT_REFRESH_SECRET: '9f8e7d6c5b4a39281706f5e4d3c2b1a09f8e7d6c5b4a39281706f5e4d3c2b1a0',
        UPLOADS_ENABLED: 'true',
        STORAGE_MODE: 'cloudinary'
      }),
    /Cloudinary credentials/
  );

  // Placeholder values rejected
  assert.throws(
    () =>
      buildEnvConfig({
        NODE_ENV: 'development',
        UPLOADS_ENABLED: 'true',
        STORAGE_MODE: 'cloudinary',
        CLOUDINARY_CLOUD_NAME: 'CHANGE_ME',
        CLOUDINARY_API_KEY: '123456',
        CLOUDINARY_API_SECRET: 'secret'
      }),
    /Cloudinary credentials/
  );

  // Invalid CLOUDINARY_URL rejected
  assert.throws(
    () =>
      buildEnvConfig({
        NODE_ENV: 'development',
        STORAGE_MODE: 'cloudinary',
        CLOUDINARY_URL: 'https://not-cloudinary.example.com'
      }),
    /CLOUDINARY_URL/
  );

  // Valid CLOUDINARY_URL populates config and defaults upload preset to shyaam_bills_signed
  const urlCfg = buildEnvConfig({
    NODE_ENV: 'development',
    UPLOADS_ENABLED: 'true',
    STORAGE_MODE: 'cloudinary',
    CLOUDINARY_URL: 'cloudinary://999888777:test_secret_xyz@shyaam-mock-cloud'
  });
  assert.equal(urlCfg.storageMode, 'cloudinary');
  assert.equal(urlCfg.cloudinary.cloudName, 'shyaam-mock-cloud');
  assert.equal(urlCfg.cloudinary.apiKey, '999888777');
  assert.equal(urlCfg.cloudinary.apiSecret, 'test_secret_xyz');
  assert.equal(urlCfg.cloudinary.uploadPreset, 'shyaam_bills_signed');

  // assertUploadsEnabled also fails closed if config object lacks credentials directly
  assert.throws(
    () =>
      assertUploadsEnabled({
        uploadsEnabled: true,
        storageMode: 'cloudinary',
        cloudinary: { cloudName: '', apiKey: '', apiSecret: '', uploadPreset: 'shyaam_bills_signed' }
      }),
    /STORAGE_NOT_CONFIGURED|incomplete/
  );
});

test('Server-side image processing validates magic bytes, strips EXIF/GPS metadata, and builds 1600px/400px WebP variants', async () => {
  // Create a 2400x1200 JPEG with embedded EXIF/GPS metadata
  const jpegWithExif = await sharp({
    create: {
      width: 2400,
      height: 1200,
      channels: 3,
      background: { r: 240, g: 245, b: 240 }
    }
  })
    .jpeg({ quality: 88 })
    .withMetadata({
      exif: {
        IFD0: { Make: 'TestPhone', Model: 'ModelX' },
        GPS: { GPSLatitudeRef: 'N', GPSLatitude: '26/1,55/1,0/1' }
      }
    })
    .toBuffer();

  const rawMeta = await sharp(jpegWithExif).metadata();
  assert.ok(rawMeta.exif && rawMeta.exif.length > 0, 'Input fixture must contain EXIF bytes');

  // Spoofed filename/extension (named .pdf even though bytes are JPEG)
  assert.equal(detectMimeFromMagicBytes(jpegWithExif), 'image/jpeg');
  const processed = await processImageAttachment(jpegWithExif, '../../spoofed_bill.pdf');

  assert.equal(processed.attachmentKind, 'IMAGE');
  assert.equal(processed.sanitizedFilename, 'spoofed_bill.jpg');
  assert.equal(processed.masterMimeType, 'image/jpeg');
  assert.equal(processed.mimeType, 'image/webp');
  assert.equal(processed.metadataStripped, true);
  assert.equal(processed.width, 2400);
  assert.equal(processed.height, 1200);

  // Master, display, and thumbnail must all have EXIF stripped
  const masterMeta = await sharp(processed.masterBuffer).metadata();
  const displayMeta = await sharp(processed.displayBuffer).metadata();
  const thumbMeta = await sharp(processed.thumbnailBuffer).metadata();

  assert.equal(masterMeta.exif, undefined, 'Sanitized master must strip EXIF/GPS');
  assert.equal(displayMeta.exif, undefined, 'Display WebP must strip EXIF/GPS');
  assert.equal(thumbMeta.exif, undefined, 'Thumbnail WebP must strip EXIF/GPS');

  assert.equal(displayMeta.format, 'webp');
  assert.equal(displayMeta.width, 1600);
  assert.equal(thumbMeta.format, 'webp');
  assert.equal(thumbMeta.width, 400);

  // Reject video/executable bytes even with .jpg filename
  const fakeBytes = Buffer.from('MZ\x90\x00not_an_image_at_all_12345');
  await assert.rejects(
    () => validateAndProcessAttachment(fakeBytes, 'innocent.jpg'),
    (err) => err.code === 'UNSUPPORTED_FILE_TYPE'
  );
});

test('PDF validation enforces magic bytes, 5 MB limit, 10-page limit, and rejects encrypted/malformed PDFs while preserving PDF format', async () => {
  const valid1Page = await createSamplePdfBuffer(1);
  const valid10Pages = await createSamplePdfBuffer(10);
  const invalid11Pages = await createSamplePdfBuffer(11);

  assert.equal(detectPdfMagicBytes(valid1Page), true);
  assert.equal(detectDocumentMimeFromMagicBytes(valid1Page), 'application/pdf');

  const res1 = await validatePdfAttachment(valid1Page, '..\\bill_statement.jpg');
  assert.equal(res1.attachmentKind, 'PDF');
  assert.equal(res1.mimeType, 'application/pdf');
  assert.equal(res1.sanitizedFilename, 'bill_statement.pdf');
  assert.equal(res1.pdfPageCount, 1);
  assert.ok(Buffer.compare(res1.pdfBuffer, valid1Page) === 0, 'PDF bytes must be preserved as PDF');

  const res10 = await validatePdfAttachment(valid10Pages, 'max_pages.pdf');
  assert.equal(res10.pdfPageCount, 10);

  await assert.rejects(
    () => validatePdfAttachment(invalid11Pages, 'too_many_pages.pdf'),
    (err) => err.code === 'PDF_PAGE_LIMIT_EXCEEDED' && err.statusCode === 400
  );

  // Oversized PDF > 5 MB
  const oversizedPdf = Buffer.alloc(5 * 1024 * 1024 + 32);
  valid1Page.copy(oversizedPdf, 0);
  await assert.rejects(
    () => validatePdfAttachment(oversizedPdf, 'huge.pdf'),
    (err) => err.code === 'FILE_TOO_LARGE' && err.statusCode === 413
  );

  // Malformed PDF rejected safely
  const malformedPdf = Buffer.from('%PDF-1.7\n1 0 obj\n<< /Broken >>\n');
  await assert.rejects(
    () => validatePdfAttachment(malformedPdf, 'broken.pdf'),
    (err) => err.code === 'MALFORMED_PDF' && err.statusCode === 400
  );

  // Encrypted PDF rejected safely
  const encryptedLikePdf = Buffer.from(
    '%PDF-1.7\n1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n' +
      '2 0 obj\n<< /Type /Pages /Kids [] /Count 0 >>\nendobj\n' +
      '3 0 obj\n<< /Filter /Standard /V 2 /R 3 /O (1234) /U (1234) /P -4 >>\nendobj\n' +
      'xref\n0 4\n0000000000 65535 f \n0000000009 00000 n \n0000000058 00000 n \n0000000115 00000 n \n' +
      'trailer\n<< /Size 4 /Root 1 0 R /Encrypt 3 0 R >>\nstartxref\n195\n%%EOF\n'
  );
  await assert.rejects(
    () => validatePdfAttachment(encryptedLikePdf, 'locked.pdf'),
    (err) => (err.code === 'ENCRYPTED_PDF_UNSUPPORTED' || err.code === 'MALFORMED_PDF') && err.statusCode === 400
  );
});

test('Cloudinary storage adapter uses authenticated delivery with shyaam_bills_signed, proxy-streams images & PDFs, and never exposes URLs', async () => {
  const cfg = buildCloudinaryTestConfig();
  const mock = createMockCloudinary();

  const pngBuffer = await sharp({
    create: { width: 800, height: 600, channels: 4, background: { r: 20, g: 120, b: 80, alpha: 1 } }
  })
    .png()
    .toBuffer();

  const storedImage = await storePrivateDocument({
    ownerId: 'user-owner-1',
    buffer: pngBuffer,
    originalFilename: 'electric_bill.png',
    config: cfg,
    cloudinaryClient: mock.client
  });

  assert.equal(storedImage.storageProvider, 'cloudinary');
  assert.equal(storedImage.attachmentKind, 'IMAGE');
  assert.equal(storedImage.cloudinaryResourceType, 'image');
  assert.equal(storedImage.cloudinaryDeliveryType, 'authenticated');
  assert.equal(mock.uploads.length, 3); // master + display + thumbnail
  for (const up of mock.uploads) {
    assert.equal(up.options.type, 'authenticated');
    assert.equal(up.options.access_mode, 'authenticated');
    assert.equal(up.options.upload_preset, 'shyaam_bills_signed');
    assert.equal(up.options.resource_type, 'image');
  }

  // Mapper never leaks Cloudinary URLs or storage keys to Android DTOs
  const dto = formatAssistanceRequest(
    {
      id: 'req-1',
      beneficiary_id: 'user-owner-1',
      institution_name: 'Board',
      bill_reference: 'REF-123456',
      bill_amount: 1000,
      outstanding_amount: 1000,
      due_date: new Date(Date.now() + 86400_000).toISOString(),
      description: 'Test bill',
      city: 'Jaipur',
      state: 'Rajasthan',
      verification_status: 'SUBMITTED',
      assistance_status: 'UNDER_REVIEW',
      created_at: new Date().toISOString(),
      updated_at: new Date().toISOString()
    },
    {
      viewerId: 'user-owner-1',
      images: [
        {
          id: 'doc-1',
          original_filename: storedImage.sanitizedFilename,
          mime_type: storedImage.mimeType,
          size_bytes: storedImage.sizeBytes,
          attachment_kind: storedImage.attachmentKind,
          pdf_page_count: null,
          cloudinary_display_key: storedImage.cloudinaryDisplayKey,
          secure_url: 'https://must-never-leak.example.com'
        }
      ]
    }
  );
  assert.equal('secure_url' in dto.images[0], false);
  assert.equal('cloudinary_display_key' in dto.images[0], false);
  assert.equal(dto.images[0].attachmentKind, 'IMAGE');

  // Proxy read uses short-lived signed URL server-side and returns raw bytes
  const expectedDisplayBytes = mock.uploads[1].buffer;
  const readResult = await readPrivateDocument({
    ...storedImage,
    variant: 'display',
    config: cfg,
    cloudinaryClient: mock.client,
    fetchImpl: async (url) => {
      assert.ok(url.includes('type=authenticated'));
      assert.ok(url.includes('expires_at='));
      return new Response(expectedDisplayBytes, { status: 200 });
    }
  });
  assert.equal(readResult.mimeType, 'image/webp');
  assert.ok(Buffer.compare(readResult.buffer, expectedDisplayBytes) === 0);

  // PDF stored as raw authenticated resource and streamed as application/pdf
  const pdfBuffer = await createSamplePdfBuffer(2);
  const storedPdf = await storePrivateDocument({
    ownerId: 'user-owner-1',
    buffer: pdfBuffer,
    originalFilename: 'hospital.pdf',
    config: cfg,
    cloudinaryClient: mock.client
  });
  assert.equal(storedPdf.attachmentKind, 'PDF');
  assert.equal(storedPdf.cloudinaryResourceType, 'raw');
  assert.equal(storedPdf.cloudinaryDeliveryType, 'authenticated');
  assert.equal(storedPdf.pdfPageCount, 2);

  const readPdf = await readPrivateDocument({
    ...storedPdf,
    config: cfg,
    cloudinaryClient: mock.client,
    fetchImpl: async () => new Response(pdfBuffer, { status: 200 })
  });
  assert.equal(readPdf.mimeType, 'application/pdf');
  assert.ok(Buffer.compare(readPdf.buffer, pdfBuffer) === 0);

  // Delete cleans up all 3 image assets + PDF asset
  await deletePrivateDocument(storedImage, { config: cfg, cloudinaryClient: mock.client });
  await deletePrivateDocument(storedPdf, { config: cfg, cloudinaryClient: mock.client });
  assert.equal(mock.destroys.length, 4);
});

test('Cloudinary partial upload failure automatically cleans up already-uploaded assets', async () => {
  const cfg = buildCloudinaryTestConfig();
  // Fail on 3rd upload call (thumbnail), after master (1) and display (2) succeeded
  const mock = createMockCloudinary({ failOnCallIndex: 3 });

  const pngBuffer = await sharp({
    create: { width: 500, height: 400, channels: 3, background: { r: 100, g: 100, b: 100 } }
  })
    .png()
    .toBuffer();

  await assert.rejects(
    () =>
      storePrivateDocument({
        ownerId: 'user-1',
        buffer: pngBuffer,
        originalFilename: 'bill.png',
        config: cfg,
        cloudinaryClient: mock.client
      }),
    (err) => err.code === 'STORAGE_UPLOAD_FAILED' && err.statusCode === 502
  );

  // Both previously uploaded assets (master + display) must be destroyed
  assert.equal(mock.uploads.length, 2);
  assert.equal(mock.destroys.length, 2);
});

test('Attachment quota enforcement allows 3 images + 1 PDF (max 4) and rejects excess images, PDFs, or total count', () => {
  const img = { attachmentKind: 'IMAGE', mimeType: 'image/webp' };
  const pdf = { attachmentKind: 'PDF', mimeType: 'application/pdf' };

  // 3 images + 1 PDF = allowed
  assert.doesNotThrow(() =>
    evaluateAttachmentQuota({
      existingDocs: [img, img],
      incomingAttachments: [img, pdf]
    })
  );

  // 4th image rejected even when total < 4 (if no PDF yet, max 3 images)
  assert.throws(
    () =>
      evaluateAttachmentQuota({
        existingDocs: [img, img, img],
        incomingAttachments: [img]
      }),
    (err) => err.code === 'IMAGE_LIMIT_EXCEEDED'
  );

  // 2nd PDF rejected even when total < 4
  assert.throws(
    () =>
      evaluateAttachmentQuota({
        existingDocs: [img, pdf],
        incomingAttachments: [pdf]
      }),
    (err) => err.code === 'PDF_LIMIT_EXCEEDED'
  );

  // 5th attachment rejected
  assert.throws(
    () =>
      evaluateAttachmentQuota({
        existingDocs: [img, img, img, pdf],
        incomingAttachments: [img]
      }),
    (err) => err.code === 'ATTACHMENT_LIMIT_EXCEEDED'
  );
});

test('handleAttachmentUploads acquires FOR UPDATE locks and cleans up Cloudinary assets on DB failure', async () => {
  const cfg = buildCloudinaryTestConfig();
  const mock = createMockCloudinary();
  const pngBuffer = await sharp({
    create: { width: 400, height: 300, channels: 3, background: { r: 30, g: 90, b: 140 } }
  })
    .png()
    .toBuffer();

  const queriesExecuted = [];
  const fakeReq = {
    params: { id: '11111111-1111-4111-8111-111111111111' },
    user: { id: 'owner-1', is_admin: false },
    ip: '127.0.0.1'
  };

  // Simulate DB constraint failure during INSERT AFTER Cloudinary upload succeeded
  await assert.rejects(
    () =>
      handleAttachmentUploads({
        req: fakeReq,
        files: [{ buffer: pngBuffer, originalname: 'bill1.png' }],
        config: cfg,
        runInTransaction: async (fn) => {
          const fakeClient = {
            async query(sql) {
              queriesExecuted.push(sql);
              if (sql.includes('FROM assistance_requests')) {
                return {
                  rows: [
                    {
                      id: fakeReq.params.id,
                      beneficiary_id: 'owner-1',
                      assistance_status: 'UNDER_REVIEW',
                      moderation_status: 'PENDING_REVIEW',
                      document_id: null
                    }
                  ]
                };
              }
              if (sql.includes('FROM documents')) {
                return { rows: [] };
              }
              if (sql.includes('INSERT INTO documents')) {
                const err = new Error('simulated db constraint failure');
                err.code = '23505';
                err.constraint = 'idx_documents_one_pdf_per_request';
                throw err;
              }
              return { rows: [] };
            }
          };
          return fn(fakeClient);
        },
        storeFn: (args) => storePrivateDocument({ ...args, cloudinaryClient: mock.client }),
        deleteFn: (doc, opts) => deletePrivateDocument(doc, { ...opts, cloudinaryClient: mock.client }),
        auditFn: async () => {}
      }),
    (err) => err.code === 'PDF_LIMIT_EXCEEDED' && err.statusCode === 400
  );

  // Verify row-level FOR UPDATE locking was used on both assistance_requests and documents
  assert.ok(queriesExecuted.some((q) => q.includes('FROM assistance_requests') && q.includes('FOR UPDATE')));
  assert.ok(queriesExecuted.some((q) => q.includes('FROM documents') && q.includes('FOR UPDATE')));

  // Verify all 3 uploaded Cloudinary assets were cleaned up after DB error
  assert.equal(mock.uploads.length, 3);
  assert.equal(mock.destroys.length, 3);
});

test('Existing local_private storage adapter remains compatible for images and PDFs', async () => {
  const tempDir = await fs.mkdtemp(path.join(os.tmpdir(), 'shyaam_local_storage_'));
  try {
    const cfg = buildEnvConfig({
      NODE_ENV: 'development',
      UPLOADS_ENABLED: 'true',
      STORAGE_MODE: 'local_private',
      LOCAL_UPLOAD_DIR: tempDir
    });

    const jpegBuffer = await sharp({
      create: { width: 600, height: 400, channels: 3, background: { r: 210, g: 210, b: 210 } }
    })
      .jpeg()
      .toBuffer();

    const storedImg = await storePrivateDocument({
      ownerId: 'owner-local',
      buffer: jpegBuffer,
      originalFilename: 'local_bill.jpg',
      config: cfg
    });
    assert.equal(storedImg.storageProvider, 'local_private');

    const readDisplay = await readPrivateDocument({ ...storedImg, variant: 'display', config: cfg });
    assert.equal(readDisplay.mimeType, 'image/webp');

    const readMaster = await readPrivateDocument({ ...storedImg, variant: 'master', config: cfg });
    assert.equal(readMaster.mimeType, 'image/jpeg');

    const pdfBuffer = await createSamplePdfBuffer(1);
    const storedPdf = await storePrivateDocument({
      ownerId: 'owner-local',
      buffer: pdfBuffer,
      originalFilename: 'local_bill.pdf',
      config: cfg
    });
    const readPdf = await readPrivateDocument({ ...storedPdf, config: cfg });
    assert.equal(readPdf.mimeType, 'application/pdf');
    assert.ok(Buffer.compare(readPdf.buffer, pdfBuffer) === 0);

    await deletePrivateDocument(storedImg, { config: cfg });
    await deletePrivateDocument(storedPdf, { config: cfg });

    await assert.rejects(
      () => readPrivateDocument({ ...storedPdf, config: cfg }),
      (err) => err.code === 'DOCUMENT_FILE_MISSING'
    );
  } finally {
    await fs.rm(tempDir, { recursive: true, force: true });
  }
});

test('Controlled synthetic JPEG/XMP, PNG, oversized/malformed rejection, and PostgreSQL metadata consistency', async () => {
  const cfg = buildCloudinaryTestConfig({ CLOUDINARY_FOLDER: 'shyaam' });
  const mock = createMockCloudinary();

  // 1. JPEG with EXIF/GPS AND XMP metadata -> all stripped across master/display/thumb
  const xmp = Buffer.from(
    '<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">' +
      '<rdf:Description rdf:about="" xmlns:dc="http://purl.org/dc/elements/1.1/">' +
      '<dc:creator>TestUser</dc:creator></rdf:Description></rdf:RDF></x:xmpmeta>',
    'utf8'
  );
  const jpegWithXmp = await sharp({
    create: { width: 1800, height: 1000, channels: 3, background: { r: 220, g: 230, b: 240 } }
  })
    .jpeg({ quality: 85 })
    .withMetadata({
      exif: { IFD0: { Make: 'TestCam' }, GPS: { GPSLatitudeRef: 'N' } },
      xmp
    })
    .toBuffer();

  const processedJpeg = await processImageAttachment(jpegWithXmp, 'bill_with_xmp.jpg', cfg);
  for (const buf of [processedJpeg.masterBuffer, processedJpeg.displayBuffer, processedJpeg.thumbnailBuffer]) {
    const meta = await sharp(buf).metadata();
    assert.equal(meta.exif, undefined);
    assert.equal(meta.xmp, undefined);
  }

  // 2. Oversized image > 5 MB rejected with 413 FILE_TOO_LARGE
  const oversizedJpeg = Buffer.alloc(5 * 1024 * 1024 + 64);
  jpegWithXmp.copy(oversizedJpeg, 0);
  await assert.rejects(
    () => validateAndProcessAttachment(oversizedJpeg, 'oversized.jpg', cfg),
    (err) => err.code === 'FILE_TOO_LARGE' && err.statusCode === 413
  );

  // 3. Corrupted JPEG header rejected with 400 CORRUPTED_IMAGE
  const malformedJpeg = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46, 0x49, 0x46, 0, 1, 1, 0, 0, 0, 0]);
  await assert.rejects(
    () => validateAndProcessAttachment(malformedJpeg, 'broken.jpg', cfg),
    (err) => err.code === 'CORRUPTED_IMAGE' && err.statusCode === 400
  );

  // 4. Full handleAttachmentUploads inserts exact PostgreSQL Cloudinary metadata for PNG + 1-page PDF
  const pngBuffer = await sharp({
    create: { width: 640, height: 480, channels: 4, background: { r: 40, g: 130, b: 90, alpha: 1 } }
  })
    .png()
    .toBuffer();
  const onePagePdf = await createSamplePdfBuffer(1);

  const insertedParams = [];
  const fakeReq = {
    params: { id: '11111111-1111-4111-8111-111111111111' },
    user: { id: 'owner-db-check', is_admin: false },
    ip: '127.0.0.1'
  };

  const result = await handleAttachmentUploads({
    req: fakeReq,
    files: [
      { buffer: pngBuffer, originalname: 'synthetic.png' },
      { buffer: onePagePdf, originalname: 'synthetic.pdf' }
    ],
    config: cfg,
    runInTransaction: async (fn) => {
      let docCounter = 0;
      return fn({
        async query(sql, params = []) {
          if (sql.includes('FROM assistance_requests')) {
            return {
              rows: [{
                id: fakeReq.params.id,
                beneficiary_id: 'owner-db-check',
                assistance_status: 'UNDER_REVIEW',
                moderation_status: 'PENDING_REVIEW',
                document_id: null
              }]
            };
          }
          if (sql.includes('FROM documents')) {
            return { rows: [] };
          }
          if (sql.includes('INSERT INTO documents')) {
            docCounter += 1;
            insertedParams.push(params);
            return {
              rows: [{
                id: `doc-${docCounter}`,
                original_filename: params[5],
                mime_type: params[6],
                size_bytes: params[7],
                attachment_kind: params[9],
                pdf_page_count: params[16],
                created_at: new Date().toISOString()
              }]
            };
          }
          return { rows: [] };
        }
      });
    },
    storeFn: (args) => storePrivateDocument({ ...args, cloudinaryClient: mock.client }),
    deleteFn: (doc, opts) => deletePrivateDocument(doc, { ...opts, cloudinaryClient: mock.client }),
    auditFn: async () => {}
  });

  assert.equal(result.length, 2);
  assert.equal(insertedParams.length, 2);

  // Verify PNG DB metadata row
  const pngRow = insertedParams[0];
  assert.equal(pngRow[3], 'cloudinary');
  assert.equal(pngRow[9], 'IMAGE');
  assert.equal(pngRow[10], 'image');
  assert.equal(pngRow[11], 'authenticated');
  assert.equal(pngRow[12], 'webp');
  assert.ok(String(pngRow[13]).startsWith('shyaam/owner-db-check/'));
  assert.ok(String(pngRow[14]).startsWith('shyaam/owner-db-check/'));
  assert.ok(String(pngRow[15]).startsWith('shyaam/owner-db-check/'));
  assert.equal(pngRow[16], null);
  assert.equal(pngRow[17], 640);
  assert.equal(pngRow[18], 480);
  assert.equal(pngRow[19], true);

  // Verify PDF DB metadata row
  const pdfRow = insertedParams[1];
  assert.equal(pdfRow[3], 'cloudinary');
  assert.equal(pdfRow[6], 'application/pdf');
  assert.equal(pdfRow[9], 'PDF');
  assert.equal(pdfRow[10], 'raw');
  assert.equal(pdfRow[11], 'authenticated');
  assert.equal(pdfRow[12], 'pdf');
  assert.ok(String(pdfRow[13]).endsWith('.pdf'));
  assert.equal(pdfRow[14], null);
  assert.equal(pdfRow[15], null);
  assert.equal(pdfRow[16], 1);
});

test('Smoke test 403 diagnostic captures X-Cld-Error and JSON message while redacting API secrets and signatures', async () => {
  const {
    redactCloudinarySecrets,
    buildSafeUploadRequestMetadata,
    inspectCloudinary403Response
  } = await import('../scripts/smoke-test-cloudinary.js');

  const cfg = buildCloudinaryTestConfig({
    CLOUDINARY_CLOUD_NAME: 'hkcqdfpx',
    CLOUDINARY_API_KEY: '999888777666',
    CLOUDINARY_API_SECRET: 'super_secret_do_not_leak',
    CLOUDINARY_FOLDER: 'shyaam'
  });

  const safeMeta = buildSafeUploadRequestMetadata(cfg, 'smoke-1');
  assert.equal(safeMeta.imageEndpoint, 'https://api.cloudinary.com/v1_1/hkcqdfpx/image/upload');
  assert.equal(safeMeta.uploadPreset, 'shyaam_bills_signed');
  assert.equal(safeMeta.deliveryType, 'authenticated');
  assert.equal(JSON.stringify(safeMeta).includes('super_secret_do_not_leak'), false);
  assert.equal(JSON.stringify(safeMeta).includes('999888777666'), false);

  const redacted = redactCloudinarySecrets(
    'Failed for api_key=999888777666&signature=abcdef123456 with secret super_secret_do_not_leak',
    cfg.cloudinary
  );
  assert.equal(redacted.includes('999888777666'), false);
  assert.equal(redacted.includes('abcdef123456'), false);
  assert.equal(redacted.includes('super_secret_do_not_leak'), false);

  const diag = await inspectCloudinary403Response({
    config: cfg,
    buffer: Buffer.from([0xff, 0xd8, 0xff, 0xe0]),
    fetchImpl: async () =>
      new Response(
        JSON.stringify({
          error: {
            message: 'User/API key does not have permission to upload to root folder with preset shyaam_bills_signed (key 999888777666)'
          }
        }),
        {
          status: 403,
          headers: {
            'Content-Type': 'application/json',
            'x-cld-error': 'Insufficient permissions for api_key=999888777666'
          }
        }
      )
  });

  assert.equal(diag.httpStatus, 403);
  assert.match(diag.cloudinaryErrorMessage, /permission/i);
  assert.equal(diag.cloudinaryErrorMessage.includes('999888777666'), false);
  assert.equal(diag.xCldError.includes('999888777666'), false);
});
