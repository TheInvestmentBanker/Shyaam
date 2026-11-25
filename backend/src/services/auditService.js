import { query } from '../db/pool.js';

export async function recordAuditEvent({
  actorId = null,
  actorRole = 'SYSTEM',
  eventType,
  targetType,
  targetId,
  metadata = {},
  ipAddress = null
}) {
  await query(
    `INSERT INTO audit_events (actor_id, actor_role, event_type, target_type, target_id, metadata, ip_address)
     VALUES ($1, $2, $3, $4, $5, $6::jsonb, $7)`,
    [actorId, actorRole, eventType, targetType, String(targetId), JSON.stringify(metadata), ipAddress]
  );
}
