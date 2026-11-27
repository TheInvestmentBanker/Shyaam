import Box from '@mui/material/Box';
import Skeleton from '@mui/material/Skeleton';
import Stack from '@mui/material/Stack';
import { SkeletonCards, SkeletonRows } from '@/components/StateViews';

export default function AdminLoading() {
  return (
    <Stack spacing={3}>
      <Box>
        <Skeleton variant="text" width={240} height={38} />
        <Skeleton variant="text" width={360} height={20} />
      </Box>
      <SkeletonCards count={3} />
      <SkeletonRows rows={4} />
    </Stack>
  );
}
