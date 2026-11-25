import { query } from '../db/pool.js';
import { sendPushToTokens } from './fcmService.js';

export async function createNotification({
  userId,
  title,
  message,
  type,
  relatedId = null
}) {
  const inserted = await query(
    `INSERT INTO notifications (user_id, title, message, notification_type, related_id)
     VALUES ($1, $2, $3, $4, $5)
     RETURNING id, user_id, title, message, notification_type, related_id, is_read, created_at`,
    [userId, title, message, type, relatedId]
  );

  // Best-effort FCM push dispatch if user has registered device tokens
  try {
    const tokenRows = await query(`SELECT token FROM fcm_tokens WHERE user_id = $1`, [userId]);
    const tokens = tokenRows.rows.map((r) => r.token);
    if (tokens.length > 0) {
      await sendPushToTokens(tokens, {
        title,
        body: message,
        data: { type, relatedId: relatedId || '' }
      });
    }
  } catch {
    // Never fail the core transaction if push dispatch fails
  }

  return inserted.rows[0];
}
