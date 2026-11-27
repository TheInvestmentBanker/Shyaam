import { redirect } from 'next/navigation';
import { getCurrentAdminSession } from '@/lib/backend-client';
import { resolveAdminRole } from '@/lib/rbac';
import { DashboardView } from '@/components/DashboardView';

export default async function DashboardPage({
  searchParams,
}: {
  searchParams: Promise<{ denied?: string }>;
}) {
  const session = await getCurrentAdminSession();
  if (!session) redirect('/login');

  const role = resolveAdminRole(session.user) ?? 'SUPER_ADMIN';
  const params = await searchParams;
  return <DashboardView adminRole={role} deniedNotice={params?.denied === '1'} />;
}
