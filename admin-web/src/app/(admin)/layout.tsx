import { redirect } from 'next/navigation';
import { getCurrentAdminSession } from '@/lib/backend-client';
import { AdminShell } from '@/components/AdminShell';

export default async function AdminGroupLayout({
  children,
}: {
  children: React.ReactNode;
}) {
  const session = await getCurrentAdminSession();
  if (!session) {
    redirect('/login');
  }

  return <AdminShell user={session.user}>{children}</AdminShell>;
}
