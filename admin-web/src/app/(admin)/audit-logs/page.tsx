import { redirect } from 'next/navigation';
import { getCurrentAdminSession } from '@/lib/backend-client';
import { hasAdminPermission, resolveAdminRole } from '@/lib/rbac';
import { AuditLogsView } from '@/components/AuditLogsView';

export default async function AuditLogsPage() {
  const session = await getCurrentAdminSession();
  if (!session) redirect('/login');

  const role = resolveAdminRole(session.user);
  if (!role || !hasAdminPermission(role, 'view_audit_logs')) {
    redirect('/dashboard?denied=1');
  }

  return <AuditLogsView />;
}
