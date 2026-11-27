import { redirect } from 'next/navigation';
import { getCurrentAdminSession } from '@/lib/backend-client';
import { hasAdminPermission, resolveAdminRole } from '@/lib/rbac';
import { AdConfigView } from '@/components/AdConfigView';

export default async function AdConfigPage() {
  const session = await getCurrentAdminSession();
  if (!session) redirect('/login');

  const role = resolveAdminRole(session.user);
  if (!role || !hasAdminPermission(role, 'view_ads')) {
    redirect('/dashboard?denied=1');
  }

  return <AdConfigView adminRole={role} />;
}
