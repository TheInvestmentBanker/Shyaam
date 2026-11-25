import express from 'express';
import { z } from 'zod';
import { query } from '../../db/pool.js';
import { requireAuth } from '../../middleware/auth.js';
import { asyncHandler } from '../../middleware/errorHandler.js';
import { formatNotification } from '../../utils/mappers.js';

const router = express.Router();

const fcmTokenSchema = z.object({
  token: z.string().trim().min(20).max(512),
  platform: z.enum(['android']).default('android')
});

router.get('/', requireAuth, asyncHandler(async (req, res) => {
  const rows = await query(
    `SELECT id, user_id, title, message, notification_type, related_id, is_read, created_at
     FROM notifications
     WHERE user_id = $1
     ORDER BY created_at DESC
     LIMIT 100`,
    [req.user.id]
  );
  res.json({ items: rows.rows.map(formatNotification) });
}));

router.get('/unread-count', requireAuth, asyncHandler(async (req, res) => {
  const result = await query(
    `SELECT COUNT(*)::int AS count FROM notifications WHERE user_id = $1 AND is_read = FALSE`,
    [req.user.id]
  );
  res.json({ unreadCount: result.rows[0]?.count || 0 });
}));

router.post('/:id/read', requireAuth, asyncHandler(async (req, res) => {
  await query(
    `UPDATE notifications SET is_read = TRUE WHERE id = $1 AND user_id = $2`,
    [req.params.id, req.user.id]
  );
  res.json({ success: true });
}));

router.post('/read-all', requireAuth, asyncHandler(async (req, res) => {
  await query(`UPDATE notifications SET is_read = TRUE WHERE user_id = $1 AND is_read = FALSE`, [req.user.id]);
  res.json({ success: true });
}));

router.post('/fcm-token', requireAuth, asyncHandler(async (req, res) => {
  const input = fcmTokenSchema.parse(req.body);
  await query(
    `INSERT INTO fcm_tokens (user_id, token, platform, updated_at)
     VALUES ($1, $2, $3, NOW())
     ON CONFLICT (token)
     DO UPDATE SET user_id = EXCLUDED.user_id, updated_at = NOW()`,
    [req.user.id, input.token, input.platform]
  );
  res.json({ success: true });
}));

export default router;
