import { redirect } from 'next/navigation';
import { getCurrentAdminSession } from '@/lib/backend-client';
import { hasAdminPermission, resolveAdminRole } from '@/lib/rbac';
import { UsersView } from '@/components/UsersView';

export default async function UsersPage({
  searchParams,
}: {
  searchParams: Promise<{ search?: string }>;
}) {
  const session = await getCurrentAdminSession();
  if (!session) redirect('/login');

  const role = resolveAdminRole(session.user);
  if (!role || !hasAdminPermission(role, 'view_users')) {
    redirect('/dashboard?denied=1');
  }

  const params = await searchParams;
  return (
    <UsersView
      currentAdminId={session.user.id}
      initialSearch={params?.search ?? ''}
      adminRole={role}
    />
  );
}
