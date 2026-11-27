import { createTheme } from '@mui/material/styles';

export const shyaamAdminTheme = createTheme({
  palette: {
    mode: 'light',
    primary: {
      main: '#267A49',
      dark: '#285B40',
      light: '#42A866',
      contrastText: '#FFFFFF',
    },
    secondary: {
      main: '#285B40',
      light: '#E5F3E8',
      contrastText: '#FFFFFF',
    },
    background: {
      default: '#F7FAF6',
      paper: '#FFFFFF',
    },
    text: {
      primary: '#28352D',
      secondary: '#53675A',
    },
    divider: '#DCE9DF',
    success: {
      main: '#27865B',
      light: '#E5F3E8',
    },
    warning: {
      main: '#D99B35',
      light: '#FDF6E7',
    },
    error: {
      main: '#C65353',
      light: '#FCEBEB',
    },
    info: {
      main: '#2D79A8',
      light: '#EBF4FA',
    },
  },
  shape: {
    borderRadius: 12,
  },
  typography: {
    fontFamily:
      '-apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif',
    h1: {
      fontSize: '1.65rem',
      fontWeight: 700,
      letterSpacing: '-0.02em',
    },
    h2: {
      fontSize: '1.15rem',
      fontWeight: 700,
    },
    button: {
      textTransform: 'none',
      fontWeight: 600,
    },
  },
  components: {
    MuiCard: {
      defaultProps: {
        elevation: 0,
      },
      styleOverrides: {
        root: {
          border: '1px solid #DCE9DF',
          borderRadius: 16,
        },
      },
    },
    MuiPaper: {
      defaultProps: {
        elevation: 0,
      },
    },
    MuiButton: {
      styleOverrides: {
        root: {
          borderRadius: 10,
          boxShadow: 'none',
          '&:hover': {
            boxShadow: 'none',
          },
        },
      },
    },
    MuiChip: {
      styleOverrides: {
        root: {
          fontWeight: 600,
        },
      },
    },
  },
});
