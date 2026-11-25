import fs from 'node:fs';
import { env } from '../config/env.js';
import { logger } from '../middleware/errorHandler.js';

let firebaseMessaging = null;
let initialized = false;

async function getMessaging() {
  if (initialized) return firebaseMessaging;
  initialized = true;

  if (!env.fcmServiceAccountPath || !fs.existsSync(env.fcmServiceAccountPath)) {
    logger.info('FCM push notifications disabled (FCM_SERVICE_ACCOUNT_PATH not configured).');
    return null;
  }

  try {
    const admin = (await import('firebase-admin')).default;
    const serviceAccount = JSON.parse(fs.readFileSync(env.fcmServiceAccountPath, 'utf8'));
    if (!admin.apps.length) {
      admin.initializeApp({
        credential: admin.credential.cert(serviceAccount)
      });
    }
    firebaseMessaging = admin.messaging();
    logger.info('FCM push notification service initialized.');
  } catch (err) {
    logger.warn({ err: err.message }, 'FCM initialization skipped; continuing with in-app notifications only.');
    firebaseMessaging = null;
  }
  return firebaseMessaging;
}

export async function sendPushToTokens(tokens, { title, body, data = {} }) {
  if (!Array.isArray(tokens) || tokens.length === 0) return { sent: 0 };
  const messaging = await getMessaging();
  if (!messaging) return { sent: 0, skipped: true };

  try {
    const response = await messaging.sendEachForMulticast({
      tokens,
      notification: { title, body },
      data: Object.fromEntries(Object.entries(data).map(([k, v]) => [k, String(v ?? '')])),
      android: {
        priority: 'high',
        notification: { channelId: 'shyaam_general' }
      }
    });
    return { sent: response.successCount, failed: response.failureCount };
  } catch (err) {
    logger.warn({ err: err.message }, 'FCM multicast send failed');
    return { sent: 0, error: err.message };
  }
}
