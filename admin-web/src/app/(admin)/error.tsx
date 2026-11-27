'use client';

import React from 'react';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Card from '@mui/material/Card';
import CardContent from '@mui/material/CardContent';
import Typography from '@mui/material/Typography';
import RefreshIcon from '@mui/icons-material/Refresh';
import WarningAmberIcon from '@mui/icons-material/WarningAmber';

export default function AdminError({
  error,
  reset,
}: {
  error: Error & { digest?: string };
  reset: () => void;
}) {
  return (
    <Card sx={{ borderColor: '#F5C6C6', textAlign: 'center', p: 4 }}>
      <CardContent>
        <Box
          sx={{
            mx: 'auto',
            width: 48,
            height: 48,
            borderRadius: '50%',
            bgcolor: '#FCEBEB',
            color: '#C65353',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
          }}
        >
          <WarningAmberIcon />
        </Box>
        <Typography variant="h2" sx={{ mt: 2 }}>
          Something went wrong in the Admin Console
        </Typography>
        <Typography variant="body2" color="text.secondary" sx={{ mt: 1, maxWidth: 460, mx: 'auto' }}>
          {error.message || 'An unexpected rendering error occurred.'}
        </Typography>
        <Button
          variant="contained"
          startIcon={<RefreshIcon />}
          onClick={reset}
          sx={{ mt: 3 }}
        >
          Try Again
        </Button>
      </CardContent>
    </Card>
  );
}
