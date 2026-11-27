import Box from '@mui/material/Box';
import Typography from '@mui/material/Typography';
import { redirect } from 'next/navigation';
import { getCurrentAdminSession } from '@/lib/backend-client';
import { LoginForm } from '@/components/LoginForm';

export default async function LoginPage({
  searchParams,
}: {
  searchParams: Promise<{ next?: string }>;
}) {
  const session = await getCurrentAdminSession();
  if (session) {
    redirect('/dashboard');
  }

  const params = await searchParams;

  return (
    <Box
      sx={{
        minHeight: '100vh',
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        justifyContent: 'center',
        bgcolor: 'background.default',
        px: 2,
        py: 6,
      }}
    >
      <LoginForm nextPath={params?.next} />
      <Typography variant="caption" color="text.secondary" sx={{ mt: 3 }}>
        Shyaam Social Assistance Platform • Non-Custodial Governance
      </Typography>
    </Box>
  );
}
