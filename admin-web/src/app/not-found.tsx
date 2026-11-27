import Link from 'next/link';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Typography from '@mui/material/Typography';
import AdminPanelSettingsIcon from '@mui/icons-material/AdminPanelSettings';

export default function NotFoundPage() {
  return (
    <Box
      sx={{
        minHeight: '100vh',
        display: 'flex',
        flexDirection: 'column',
        alignItems: 'center',
        justifyContent: 'center',
        bgcolor: 'background.default',
        px: 3,
        textAlign: 'center',
      }}
    >
      <Box
        sx={{
          width: 52,
          height: 52,
          borderRadius: 3,
          bgcolor: '#E5F3E8',
          color: '#285B40',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
        }}
      >
        <AdminPanelSettingsIcon />
      </Box>
      <Typography variant="h1" sx={{ mt: 2 }}>
        Page Not Found
      </Typography>
      <Typography variant="body2" color="text.secondary" sx={{ mt: 1, maxWidth: 420 }}>
        The requested route does not exist inside the Shyaam Administration Console.
      </Typography>
      <Button
        component={Link}
        href="/dashboard"
        variant="contained"
        sx={{ mt: 3 }}
      >
        Return to Dashboard
      </Button>
    </Box>
  );
}
