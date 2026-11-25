import test from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import express from 'express';
import multer from 'multer';
import { ZodError } from 'zod';

import { createApp } from '../src/app.js';
import { authSchemas } from '../src/routes/v1/auth.js';
import requestsRouter, { requestSchemas } from '../src/routes/v1/requests.js';
import { errorHandler } from '../src/middleware/errorHandler.js';
import { createUploadsEnabledMiddleware } from '../src/middleware/uploadGuard.js';
import { MAX_IMAGES_PER_REQUEST, validateDocumentUpload } from '../src/services/storageService.js';
import { sendPushToTokens } from '../src/services/fcmService.js';

const VALID_JPEG_BYTES = new Uint8Array([
  0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46,
  0x49, 0x46, 0x00, 0x01, 0x01, 0x00, 0x00, 0x01
]);
const VALID_PNG_BYTES = new Uint8Array([
  0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a,
  0x00, 0x00, 0x00, 0x0d, 0x49, 0x48, 0x44, 0x52
]);

async function withLocalServer(app, fn) {
  const server = http.createServer(app);
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  const { port } = server.address();
  const baseUrl = `http://127.0.0.1:${port}`;
  try {
    return await fn(baseUrl);
  } finally {
    await new Promise((resolve) => server.close(resolve));
  }
}

test('Zod v4 validates all existing auth and request schemas and preserves error contract', () => {
  // 1. registerSchema accepts valid payload
  const validReg = authSchemas.registerSchema.parse({
    email: '  donor@example.org  ',
    mobileNumber: '9876543210',
    password: 'StrongPassword#2026',
    fullName: 'Asha Sharma',
    city: 'Jaipur',
    state: 'Rajasthan',
    acceptedTerms: true
  });
  assert.equal(validReg.email, 'donor@example.org');
  assert.equal(validReg.acceptedTerms, true);

  // 2. registerSchema rejects acceptedTerms: false with the exact preserved message (migrated from v3 errorMap)
  let caughtErr = null;
  try {
    authSchemas.registerSchema.parse({
      email: 'donor@example.org',
      mobileNumber: '9876543210',
      password: 'StrongPassword#2026',
      fullName: 'Asha Sharma',
      city: 'Jaipur',
      state: 'Rajasthan',
      acceptedTerms: false
    });
  } catch (err) {
    caughtErr = err;
  }
  assert.ok(caughtErr instanceof ZodError);
  assert.equal(caughtErr.issues[0].message, 'You must accept the Terms and Privacy Policy.');

  // Verify errorHandler formats Zod v4 ZodError with identical HTTP 400 VALIDATION_ERROR contract
  let capturedStatus = null;
  let capturedJson = null;
  const mockRes = {
    status(code) {
      capturedStatus = code;
      return this;
    },
    json(body) {
      capturedJson = body;
      return this;
    }
  };
  errorHandler(caughtErr, { originalUrl: '/v1/auth/register' }, mockRes, () => {});
  assert.equal(capturedStatus, 400);
  assert.equal(capturedJson.error.code, 'VALIDATION_ERROR');
  assert.equal(capturedJson.error.details[0].field, 'acceptedTerms');
  assert.equal(capturedJson.error.details[0].message, 'You must accept the Terms and Privacy Policy.');

  // 3. Remaining auth schemas validate cleanly under Zod v4
  assert.equal(
    authSchemas.loginSchema.parse({ email: 'a@b.com', password: 'x' }).email,
    'a@b.com'
  );
  assert.equal(
    authSchemas.refreshSchema.parse({ refreshToken: '12345678901234567890' }).refreshToken.length,
    20
  );
  assert.equal(
    authSchemas.updateProfileSchema.parse({ publicVisibility: 'ANONYMOUS', recognitionPreference: 'OPT_OUT' })
      .recognitionPreference,
    'OPT_OUT'
  );
  assert.equal(
    authSchemas.changePasswordSchema.parse({ currentPassword: 'old', newPassword: 'NewPassword123' }).newPassword,
    'NewPassword123'
  );
  assert.equal(authSchemas.forgotPasswordSchema.parse({ email: 'user@example.com' }).email, 'user@example.com');
  assert.equal(
    authSchemas.resetPasswordSchema.parse({ token: '12345678901234567890', newPassword: 'NewPassword123' }).token,
    '12345678901234567890'
  );

  // 4. Request schemas validate defaults and refine() constraint under Zod v4
  const validReq = requestSchemas.createRequestSchema.parse({
    category: 'HEALTHCARE',
    institutionName: 'City Hospital',
    billReference: 'INV-2026-001',
    billAmount: 5000,
    outstandingAmount: 4000,
    dueDate: Date.now() + 86400_000,
    description: 'Hospital surgery bill assistance request.',
    city: 'Pune',
    state: 'Maharashtra'
  });
  assert.equal(validReq.publicVisibility, 'FIRST_NAME_ONLY');

  assert.throws(
    () =>
      requestSchemas.createRequestSchema.parse({
        category: 'HEALTHCARE',
        institutionName: 'City Hospital',
        billReference: 'INV-2026-001',
        billAmount: 5000,
        outstandingAmount: 6000,
        dueDate: Date.now() + 86400_000,
        description: 'Hospital surgery bill assistance request.',
        city: 'Pune',
        state: 'Maharashtra'
      }),
    /Outstanding amount cannot exceed total bill amount/
  );
});

test('Multer 2 memoryStorage handles array/single uploads, enforces fileSize & fileCount limits, and integrates with magic-byte validation', async () => {
  const testApp = express();
  const testUpload = multer({
    storage: multer.memoryStorage(),
    limits: {
      fileSize: 512, // small test limit to exercise LIMIT_FILE_SIZE cleanly
      files: MAX_IMAGES_PER_REQUEST
    }
  });

  testApp.post('/array', testUpload.array('images', MAX_IMAGES_PER_REQUEST), (req, res, next) => {
    try {
      const validated = (req.files || []).map((f) => validateDocumentUpload(f.buffer, f.originalname));
      res.status(200).json({ count: validated.length, mimes: validated.map((v) => v.mimeType) });
    } catch (err) {
      next(err);
    }
  });

  testApp.post('/single', testUpload.single('document'), (req, res, next) => {
    try {
      const validated = validateDocumentUpload(req.file?.buffer, req.file?.originalname);
      res.status(200).json({ mimeType: validated.mimeType });
    } catch (err) {
      next(err);
    }
  });

  testApp.use(errorHandler);

  await withLocalServer(testApp, async (baseUrl) => {
    // 1. Valid multi-image array upload (JPEG + PNG)
    const okForm = new FormData();
    okForm.append('images', new Blob([VALID_JPEG_BYTES], { type: 'image/jpeg' }), 'bill1.jpg');
    okForm.append('images', new Blob([VALID_PNG_BYTES], { type: 'image/png' }), 'bill2.png');
    const okRes = await fetch(`${baseUrl}/array`, { method: 'POST', body: okForm });
    assert.equal(okRes.status, 200);
    const okJson = await okRes.json();
    assert.equal(okJson.count, 2);
    assert.deepEqual(okJson.mimes, ['image/jpeg', 'image/png']);

    // 2. Valid single-image upload
    const singleForm = new FormData();
    singleForm.append('document', new Blob([VALID_JPEG_BYTES], { type: 'image/jpeg' }), 'single.jpg');
    const singleRes = await fetch(`${baseUrl}/single`, { method: 'POST', body: singleForm });
    assert.equal(singleRes.status, 200);
    assert.equal((await singleRes.json()).mimeType, 'image/jpeg');

    // 3. Oversized file (> 512 bytes) -> 413 FILE_TOO_LARGE
    const bigBuf = new Uint8Array(1024);
    bigBuf.set(VALID_JPEG_BYTES, 0);
    const bigForm = new FormData();
    bigForm.append('images', new Blob([bigBuf], { type: 'image/jpeg' }), 'too_big.jpg');
    const bigRes = await fetch(`${baseUrl}/array`, { method: 'POST', body: bigForm });
    assert.equal(bigRes.status, 413);
    assert.equal((await bigRes.json()).error.code, 'FILE_TOO_LARGE');

    // 4. File count limit (> 7 files) -> 400 IMAGE_LIMIT_EXCEEDED
    const tooManyForm = new FormData();
    for (let i = 0; i < MAX_IMAGES_PER_REQUEST + 1; i += 1) {
      tooManyForm.append('images', new Blob([VALID_JPEG_BYTES], { type: 'image/jpeg' }), `bill_${i}.jpg`);
    }
    const tooManyRes = await fetch(`${baseUrl}/array`, { method: 'POST', body: tooManyForm });
    assert.equal(tooManyRes.status, 400);
    assert.equal((await tooManyRes.json()).error.code, 'IMAGE_LIMIT_EXCEEDED');

    // 5. Spoofed PDF disguised as .jpg -> 400 UNSUPPORTED_FILE_TYPE via magic-byte check
    const spoofForm = new FormData();
    spoofForm.append('images', new Blob(['%PDF-1.7\nfake image payload'], { type: 'image/jpeg' }), 'fake.jpg');
    const spoofRes = await fetch(`${baseUrl}/array`, { method: 'POST', body: spoofForm });
    assert.equal(spoofRes.status, 400);
    assert.equal((await spoofRes.json()).error.code, 'UNSUPPORTED_FILE_TYPE');
  });
});

test('Upload-disabled middleware executes strictly BEFORE Multer and requireAuth on all upload routes', () => {
  const uploadPaths = ['/:id/images', '/:id/document'];
  for (const routePath of uploadPaths) {
    const layer = requestsRouter.stack.find(
      (l) => l.route && l.route.path === routePath && l.route.methods.post
    );
    assert.ok(layer, `Expected POST ${routePath} route to exist`);
    const names = layer.route.stack.map((s) => s.handle.name);
    const guardIdx = names.indexOf('requireUploadsEnabledMiddleware');
    const authIdx = names.indexOf('requireAuth');
    const multerIdx = names.indexOf('multerMiddleware');

    assert.ok(guardIdx >= 0, `Missing requireUploadsEnabledMiddleware on POST ${routePath}: ${names.join(', ')}`);
    assert.ok(authIdx > guardIdx, `requireUploadsEnabledMiddleware must precede requireAuth on POST ${routePath}`);
    assert.ok(multerIdx > guardIdx, `requireUploadsEnabledMiddleware must precede multerMiddleware on POST ${routePath}`);
  }

  // Unit spy confirming Multer is never invoked when uploads are disabled
  let multerCalled = false;
  const guard = createUploadsEnabledMiddleware(() => ({ uploadsEnabled: false, storageMode: 'disabled' }));
  let forwardedErr = null;
  guard({}, {}, (err) => {
    forwardedErr = err;
    if (!err) multerCalled = true;
  });
  assert.equal(multerCalled, false);
  assert.equal(forwardedErr?.statusCode, 503);
  assert.equal(forwardedErr?.code, 'UPLOADS_DISABLED');
});

test('Disabled upload routes on live Express app return HTTP 503 UPLOADS_DISABLED without Multer parsing or database activity', async () => {
  const app = createApp();
  await withLocalServer(app, async (baseUrl) => {
    for (const [endpoint, field] of [
      ['/v1/requests/11111111-1111-4111-8111-111111111111/images', 'images'],
      ['/v1/requests/11111111-1111-4111-8111-111111111111/document', 'document']
    ]) {
      const form = new FormData();
      form.append(field, new Blob([VALID_JPEG_BYTES], { type: 'image/jpeg' }), 'bill.jpg');

      const res = await fetch(`${baseUrl}${endpoint}`, {
        method: 'POST',
        headers: { Authorization: 'Bearer not-even-queried-in-db' },
        body: form
      });
      assert.equal(res.status, 503, `Expected 503 on ${endpoint}, got ${res.status}`);
      const json = await res.json();
      assert.equal(json.error.code, 'UPLOADS_DISABLED');
    }
  });
});

test('FCM push service safely skips firebase-admin import when FCM_SERVICE_ACCOUNT_PATH is empty', async () => {
  const result = await sendPushToTokens(['fake-device-token-1234567890'], {
    title: 'Test',
    body: 'Body'
  });
  assert.deepEqual(result, { sent: 0, skipped: true });
});
