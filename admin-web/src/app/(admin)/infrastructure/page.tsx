import { redirect } from 'next/navigation';
import { getCurrentAdminSession } from '@/lib/backend-client';
import { hasAdminPermission, resolveAdminRole } from '@/lib/rbac';
import { InfrastructureView } from '@/components/InfrastructureView';

export default async function InfrastructurePage() {
  const session = await getCurrentAdminSession();
  if (!session) redirect('/login');

  const role = resolveAdminRole(session.user);
  if (!role || !hasAdminPermission(role, 'view_infrastructure')) {
    redirect('/dashboard?denied=1');
  }

  return <InfrastructureView adminRole={role} />;
}
