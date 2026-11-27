import { redirect } from 'next/navigation';
import { getCurrentAdminSession } from '@/lib/backend-client';

export default async function HomePage() {
  const session = await getCurrentAdminSession();
  redirect(session ? '/dashboard' : '/login');
}
