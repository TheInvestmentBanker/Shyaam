'use client';

import React, { useState } from 'react';
import { useRouter } from 'next/navigation';
import Alert from '@mui/material/Alert';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Card from '@mui/material/Card';
import CardContent from '@mui/material/CardContent';
import IconButton from '@mui/material/IconButton';
import InputAdornment from '@mui/material/InputAdornment';
import Stack from '@mui/material/Stack';
import TextField from '@mui/material/TextField';
import Typography from '@mui/material/Typography';
import AdminPanelSettingsIcon from '@mui/icons-material/AdminPanelSettings';
import EmailOutlinedIcon from '@mui/icons-material/EmailOutlined';
import LockOutlinedIcon from '@mui/icons-material/LockOutlined';
import VisibilityIcon from '@mui/icons-material/Visibility';
import VisibilityOffIcon from '@mui/icons-material/VisibilityOff';
import { bffFetch, BffApiError } from '@/lib/api-client';
import type { AdminUser } from '@/types/admin';

function sanitizeNextPath(rawNext: string | undefined): string {
  if (!rawNext || !rawNext.startsWith('/') || rawNext.startsWith('//')) {
    return '/dashboard';
  }
  return rawNext;
}

export function LoginForm({ nextPath }: { nextPath?: string }) {
  const router = useRouter();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    setError(null);

    const trimmedEmail = email.trim();
    if (!trimmedEmail || !trimmedEmail.includes('@')) {
      setError('Please enter a valid administrator email address.');
      return;
    }
    if (!password) {
      setError('Please enter your password.');
      return;
    }

    setSubmitting(true);
    try {
      await bffFetch<{ authenticated: boolean; user: AdminUser }>('/api/auth/login', {
        method: 'POST',
        body: { email: trimmedEmail, password },
        redirectOnUnauthorized: false,
      });

      const target = sanitizeNextPath(nextPath);
      router.replace(target);
      router.refresh();
    } catch (err) {
      if (err instanceof BffApiError) {
        setError(err.message);
      } else {
        setError('Unable to sign in right now. Please try again.');
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <Card sx={{ width: '100%', maxWidth: 440, borderRadius: 4 }}>
      <CardContent sx={{ p: 4 }}>
        <Stack alignItems="center" textAlign="center" spacing={1}>
          <Box
            sx={{
              width: 56,
              height: 56,
              borderRadius: 3.5,
              bgcolor: '#285B40',
              color: '#FFFFFF',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
            }}
          >
            <AdminPanelSettingsIcon sx={{ fontSize: 30 }} />
          </Box>
          <Typography variant="h1" sx={{ pt: 1 }}>
            Shyaam Administration
          </Typography>
          <Typography variant="body2" color="text.secondary">
            Sign in with your server-promoted moderator account
          </Typography>
        </Stack>

        {error ? (
          <Alert
            severity="error"
            variant="outlined"
            sx={{
              mt: 3,
              bgcolor: '#FCEBEB',
              borderColor: '#F5C6C6',
              color: '#9B3B3B',
            }}
          >
            {error}
          </Alert>
        ) : null}

        <Box component="form" onSubmit={handleSubmit} noValidate sx={{ mt: 3 }}>
          <Stack spacing={2.25}>
            <TextField
              id="admin-email"
              name="email"
              type="email"
              label="Administrator Email"
              placeholder="moderator@shyaam.org"
              autoComplete="email"
              required
              fullWidth
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              slotProps={{
                input: {
                  startAdornment: (
                    <InputAdornment position="start">
                      <EmailOutlinedIcon fontSize="small" color="action" />
                    </InputAdornment>
                  ),
                },
              }}
            />

            <TextField
              id="admin-password"
              name="password"
              type={showPassword ? 'text' : 'password'}
              label="Password"
              placeholder="Enter your password"
              autoComplete="current-password"
              required
              fullWidth
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              slotProps={{
                input: {
                  startAdornment: (
                    <InputAdornment position="start">
                      <LockOutlinedIcon fontSize="small" color="action" />
                    </InputAdornment>
                  ),
                  endAdornment: (
                    <InputAdornment position="end">
                      <IconButton
                        aria-label={showPassword ? 'Hide password' : 'Show password'}
                        onClick={() => setShowPassword((prev) => !prev)}
                        edge="end"
                        size="small"
                      >
                        {showPassword ? (
                          <VisibilityOffIcon fontSize="small" />
                        ) : (
                          <VisibilityIcon fontSize="small" />
                        )}
                      </IconButton>
                    </InputAdornment>
                  ),
                },
              }}
            />

            <Button
              type="submit"
              variant="contained"
              size="large"
              fullWidth
              disabled={submitting}
              sx={{ py: 1.4 }}
            >
              {submitting ? 'Verifying administrator session...' : 'Sign In to Console'}
            </Button>
          </Stack>
        </Box>

        <Box
          sx={{
            mt: 3,
            p: 2,
            borderRadius: 2.5,
            border: '1px solid #DCE9DF',
            bgcolor: '#F7FAF6',
          }}
        >
          <Typography variant="caption" fontWeight={700} color="secondary.main" display="block">
            Security & Access Policy
          </Typography>
          <Typography variant="caption" color="text.secondary" sx={{ mt: 0.5, display: 'block', lineHeight: 1.5 }}>
            Tokens are sealed server-side inside encrypted <code className="font-mono">HttpOnly</code>{' '}
            cookies and never exposed to browser scripts. Standard community accounts without
            database <code className="font-mono">is_admin = TRUE</code> are denied access.
          </Typography>
        </Box>
      </CardContent>
    </Card>
  );
}
