import { redirect } from 'next/navigation';
import { getCurrentAdminSession } from '@/lib/backend-client';
import { hasAdminPermission, resolveAdminRole } from '@/lib/rbac';
import { RequestsModerationView } from '@/components/RequestsModerationView';
import type { ModerationStatus } from '@/types/admin';

const VALID_STATUSES = new Set<ModerationStatus>([
  'PENDING_REVIEW',
  'APPROVED',
  'NEEDS_CHANGES',
  'REJECTED',
]);

export default async function RequestsPage({
  searchParams,
}: {
  searchParams: Promise<{ status?: string; requestId?: string }>;
}) {
  const session = await getCurrentAdminSession();
  if (!session) redirect('/login');

  const role = resolveAdminRole(session.user);
  if (!role || !hasAdminPermission(role, 'view_requests')) {
    redirect('/dashboard?denied=1');
  }

  const params = await searchParams;
  const rawStatus = params?.status?.toUpperCase() as ModerationStatus | undefined;
  const initialStatusFilter =
    rawStatus && VALID_STATUSES.has(rawStatus) ? rawStatus : 'ALL';

  return (
    <RequestsModerationView
      initialStatusFilter={initialStatusFilter}
      initialRequestId={params?.requestId}
      adminRole={role}
    />
  );
}
