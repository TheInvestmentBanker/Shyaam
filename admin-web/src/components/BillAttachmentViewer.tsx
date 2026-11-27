'use client';

import React, { useEffect, useMemo, useState } from 'react';
import Alert from '@mui/material/Alert';
import Box from '@mui/material/Box';
import Button from '@mui/material/Button';
import Chip from '@mui/material/Chip';
import CircularProgress from '@mui/material/CircularProgress';
import Dialog from '@mui/material/Dialog';
import DialogContent from '@mui/material/DialogContent';
import DialogTitle from '@mui/material/DialogTitle';
import IconButton from '@mui/material/IconButton';
import Stack from '@mui/material/Stack';
import Typography from '@mui/material/Typography';
import CloseIcon from '@mui/icons-material/Close';
import ImageOutlinedIcon from '@mui/icons-material/ImageOutlined';
import LockOutlinedIcon from '@mui/icons-material/LockOutlined';
import OpenInFullIcon from '@mui/icons-material/OpenInFull';
import OpenInNewIcon from '@mui/icons-material/OpenInNew';
import PictureAsPdfOutlinedIcon from '@mui/icons-material/PictureAsPdfOutlined';
import RotateRightIcon from '@mui/icons-material/RotateRight';
import VisibilityOutlinedIcon from '@mui/icons-material/VisibilityOutlined';
import ZoomInIcon from '@mui/icons-material/ZoomIn';
import ZoomOutIcon from '@mui/icons-material/ZoomOut';
import { formatBytes } from '@/lib/formatters';
import type { AssistanceRequestItem, BillImageMeta } from '@/types/admin';

function isPdfAttachment(meta?: BillImageMeta | null, fallbackFilename?: string | null): boolean {
  if (!meta) {
    return Boolean(fallbackFilename && fallbackFilename.toLowerCase().endsWith('.pdf'));
  }
  return (
    meta.attachmentKind === 'PDF' ||
    meta.mimeType?.toLowerCase() === 'application/pdf' ||
    meta.filename?.toLowerCase().endsWith('.pdf')
  );
}

export function BillAttachmentViewer({
  request,
  canInspectDocuments = true,
}: {
  request: AssistanceRequestItem;
  canInspectDocuments?: boolean;
}) {
  const [activeIdx, setActiveIdx] = useState(0);
  const [loading, setLoading] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [retryNonce, setRetryNonce] = useState(0);
  const [zoomOpen, setZoomOpen] = useState(false);
  const [zoomScale, setZoomScale] = useState(1);
  const [rotationDeg, setRotationDeg] = useState(0);
  const [useMasterVariant, setUseMasterVariant] = useState(false);

  useEffect(() => {
    setActiveIdx(0);
    setLoadError(null);
    setZoomOpen(false);
    setZoomScale(1);
    setRotationDeg(0);
    setUseMasterVariant(false);
  }, [request.id]);

  const activeMeta: BillImageMeta | null = useMemo(() => {
    if (request.images.length === 0) return null;
    return request.images[activeIdx] ?? request.images[0] ?? null;
  }, [request.images, activeIdx]);

  const activeIsPdf = useMemo(
    () => isPdfAttachment(activeMeta, request.documentFilename),
    [activeMeta, request.documentFilename]
  );

  const attachmentCounts = useMemo(() => {
    let images = 0;
    let pdfs = 0;
    let totalPdfPages = 0;
    for (const item of request.images) {
      if (isPdfAttachment(item)) {
        pdfs += 1;
        totalPdfPages += item.pdfPageCount ?? 1;
      } else {
        images += 1;
      }
    }
    return { images, pdfs, totalPdfPages };
  }, [request.images]);

  const activeDisplayUrl = useMemo(() => {
    if (!canInspectDocuments) return null;
    const variantParam = !activeIsPdf && useMasterVariant ? '&variant=master' : '';
    if (activeMeta) {
      return `/api/admin/requests/${encodeURIComponent(request.id)}/images/${encodeURIComponent(
        activeMeta.id
      )}?v=${retryNonce}${variantParam}`;
    }
    if (request.hasDocument) {
      return `/api/admin/requests/${encodeURIComponent(request.id)}/document?v=${retryNonce}${variantParam}`;
    }
    return null;
  }, [canInspectDocuments, activeMeta, activeIsPdf, useMasterVariant, request.id, request.hasDocument, retryNonce]);

  useEffect(() => {
    if (activeDisplayUrl) {
      setLoading(true);
      setLoadError(null);
    } else {
      setLoading(false);
      setLoadError(null);
    }
  }, [activeDisplayUrl]);

  const totalAttachmentCount =
    request.images.length || (request.hasDocument ? 1 : 0);

  return (
    <Box
      sx={{
        p: 2,
        borderRadius: 3,
        border: '1px solid #DCE9DF',
        bgcolor: '#F7FAF6',
      }}
    >
      <Stack
        direction="row"
        justifyContent="space-between"
        alignItems="center"
        flexWrap="wrap"
        gap={1}
        mb={1.5}
      >
        <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
          {activeIsPdf ? (
            <PictureAsPdfOutlinedIcon fontSize="small" color="error" />
          ) : (
            <ImageOutlinedIcon fontSize="small" color="secondary" />
          )}
          <Typography variant="subtitle2" fontWeight={700}>
            Private Bill Attachments ({totalAttachmentCount})
          </Typography>
          {attachmentCounts.images > 0 || attachmentCounts.pdfs > 0 ? (
            <Chip
              size="small"
              variant="outlined"
              label={[
                attachmentCounts.images > 0
                  ? `${attachmentCounts.images} Image${attachmentCounts.images > 1 ? 's' : ''}`
                  : null,
                attachmentCounts.pdfs > 0
                  ? `${attachmentCounts.pdfs} PDF (${attachmentCounts.totalPdfPages}p)`
                  : null,
              ]
                .filter(Boolean)
                .join(' • ')}
              sx={{ height: 22, fontSize: '0.68rem', bgcolor: 'background.paper' }}
            />
          ) : null}
          {(() => {
            const isApproved = request.moderationStatus === 'APPROVED';
            const isPublicActive = [
              'AVAILABLE',
              'CONTACT_REQUESTED',
              'CONNECTED',
              'ASSISTANCE_IN_PROGRESS',
              'HELP_REPORTED',
            ].includes(request.assistanceStatus);
            const helperActiveNow = Boolean(request.helperBillVisibility && isApproved && isPublicActive);
            const chipLabel = !request.helperBillVisibility
              ? 'Helper Bill Visibility: Private to Moderators'
              : helperActiveNow
                ? 'Helper Bill Visibility: Shared to Helpers Now'
                : !isApproved
                  ? 'Helper Bill Visibility: Enabled (Blocked until Approved)'
                  : 'Helper Bill Visibility: Closed (Blocked from Helpers)';
            return (
              <Chip
                size="small"
                icon={
                  helperActiveNow ? (
                    <VisibilityOutlinedIcon fontSize="inherit" />
                  ) : (
                    <LockOutlinedIcon fontSize="inherit" />
                  )
                }
                label={chipLabel}
                sx={{
                  height: 22,
                  fontSize: '0.68rem',
                  bgcolor: helperActiveNow ? '#E5F3E8' : '#F0F4F1',
                  color: helperActiveNow ? '#285B40' : '#53675A',
                }}
              />
            );
          })()}
        </Stack>

        {activeDisplayUrl ? (
          <Stack direction="row" spacing={1}>
            <Button
              size="small"
              variant="outlined"
              startIcon={<OpenInFullIcon fontSize="small" />}
              onClick={() => {
                setZoomScale(1);
                setRotationDeg(0);
                setZoomOpen(true);
              }}
              sx={{ bgcolor: 'background.paper', borderColor: '#DCE9DF' }}
            >
              Expand
            </Button>
          </Stack>
        ) : null}
      </Stack>

      {request.images.length > 1 ? (
        <Stack direction="row" spacing={1} flexWrap="wrap" mb={1.5}>
          {request.images.map((item, idx) => {
            const pdf = isPdfAttachment(item);
            return (
              <Button
                key={item.id}
                size="small"
                variant={idx === activeIdx ? 'contained' : 'outlined'}
                startIcon={
                  pdf ? (
                    <PictureAsPdfOutlinedIcon fontSize="inherit" />
                  ) : (
                    <ImageOutlinedIcon fontSize="inherit" />
                  )
                }
                onClick={() => {
                  setActiveIdx(idx);
                  setUseMasterVariant(false);
                }}
              >
                {pdf
                  ? `PDF${item.pdfPageCount ? ` (${item.pdfPageCount}p)` : ''}`
                  : `Image ${idx + 1}`}
              </Button>
            );
          })}
        </Stack>
      ) : null}

      {activeMeta ? (
        <Typography variant="caption" color="text.secondary" display="block" mb={1}>
          {activeMeta.filename} • {formatBytes(activeMeta.sizeBytes)} • {activeMeta.mimeType}
          {activeIsPdf && activeMeta.pdfPageCount
            ? ` • ${activeMeta.pdfPageCount} page${activeMeta.pdfPageCount === 1 ? '' : 's'}`
            : ''}
        </Typography>
      ) : null}

      {!canInspectDocuments ? (
        <Alert severity="info" variant="outlined" sx={{ bgcolor: 'background.paper' }}>
          Private bill document previews are restricted to Moderator, Operations, and Super Admin
          roles. Metadata remains visible above.
        </Alert>
      ) : activeDisplayUrl ? (
        <Box
          sx={{
            minHeight: activeIsPdf ? 380 : 220,
            borderRadius: 2.5,
            border: '1px solid #DCE9DF',
            bgcolor: 'background.paper',
            display: 'flex',
            flexDirection: 'column',
            alignItems: 'center',
            justifyContent: 'center',
            p: 1.5,
          }}
        >
          {loading ? (
            <Stack direction="row" spacing={1.5} alignItems="center" sx={{ py: 3 }}>
              <CircularProgress size={18} />
              <Typography variant="caption" color="text.secondary">
                Streaming private {activeIsPdf ? 'PDF document' : 'image'} securely via BFF...
              </Typography>
            </Stack>
          ) : null}

          {loadError ? (
            <Box textAlign="center" p={2}>
              <Typography variant="caption" color="error" display="block">
                {loadError}
              </Typography>
              <Button
                size="small"
                variant="outlined"
                sx={{ mt: 1 }}
                onClick={() => setRetryNonce((n) => n + 1)}
              >
                Retry Load
              </Button>
            </Box>
          ) : activeIsPdf ? (
            <Stack spacing={1} sx={{ width: '100%' }}>
              <Box
                component="iframe"
                src={activeDisplayUrl}
                title={`Private bill PDF ${activeMeta?.filename ?? request.institutionName}`}
                onLoad={() => setLoading(false)}
                sx={{
                  width: '100%',
                  height: 360,
                  border: '1px solid #DCE9DF',
                  borderRadius: 2,
                  display: loading ? 'none' : 'block',
                }}
              />
              <Stack direction="row" justifyContent="space-between" alignItems="center" flexWrap="wrap" gap={1}>
                <Typography variant="caption" color="text.secondary">
                  Multi-page PDF streamed securely through Admin BFF (Cloudinary URLs never exposed).
                </Typography>
                <Button
                  size="small"
                  component="a"
                  href={activeDisplayUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                  endIcon={<OpenInNewIcon fontSize="inherit" />}
                >
                  Open PDF Tab
                </Button>
              </Stack>
            </Stack>
          ) : (
            <Box
              component="img"
              src={activeDisplayUrl}
              alt={`Private bill attachment ${activeIdx + 1} for ${request.institutionName}`}
              onLoad={() => setLoading(false)}
              onError={() => {
                setLoading(false);
                setLoadError(
                  'Unable to load private bill image (storage may be disabled or file missing).'
                );
              }}
              sx={{
                display: loading ? 'none' : 'block',
                maxHeight: 288,
                maxWidth: '100%',
                objectFit: 'contain',
                borderRadius: 2,
              }}
            />
          )}
        </Box>
      ) : (
        <Box
          sx={{
            p: 2,
            borderRadius: 2.5,
            border: '1px dashed #DCE9DF',
            bgcolor: 'background.paper',
          }}
        >
          <Typography variant="caption" fontWeight={700} color="text.primary" display="block">
            Document Review Unavailable
          </Typography>
          <Typography variant="caption" color="text.secondary" sx={{ mt: 0.5, display: 'block' }}>
            Private bill document uploads are currently disabled or no file is attached to this
            request. Authenticated BFF-proxied image and PDF previews appear here once stored.
          </Typography>
        </Box>
      )}

      <Dialog
        open={zoomOpen && Boolean(activeDisplayUrl)}
        onClose={() => setZoomOpen(false)}
        maxWidth="lg"
        fullWidth={activeIsPdf}
        aria-label={activeIsPdf ? 'Expanded bill PDF preview' : 'Expanded bill image preview'}
      >
        <DialogTitle
          sx={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            flexWrap: 'wrap',
            gap: 1,
            py: 1.5,
            borderBottom: '1px solid #DCE9DF',
          }}
        >
          <Box>
            <Typography variant="subtitle2" fontWeight={700}>
              {activeMeta?.filename || request.documentFilename || request.institutionName}
            </Typography>
            <Typography variant="caption" color="text.secondary">
              {activeIsPdf
                ? `Multi-page PDF (${activeMeta?.pdfPageCount ?? '—'} pages) • BFF authenticated stream`
                : `${Math.round(zoomScale * 100)}% zoom • ${useMasterVariant ? 'Original Sanitized Master' : 'Display WebP'}`}
            </Typography>
          </Box>

          <Stack direction="row" spacing={0.75} alignItems="center" flexWrap="wrap">
            {!activeIsPdf ? (
              <>
                <IconButton
                  size="small"
                  aria-label="Zoom out"
                  onClick={() => setZoomScale((s) => Math.max(0.5, Number((s - 0.25).toFixed(2))))}
                >
                  <ZoomOutIcon fontSize="small" />
                </IconButton>
                <IconButton
                  size="small"
                  aria-label="Zoom in"
                  onClick={() => setZoomScale((s) => Math.min(3, Number((s + 0.25).toFixed(2))))}
                >
                  <ZoomInIcon fontSize="small" />
                </IconButton>
                <IconButton
                  size="small"
                  aria-label="Rotate 90 degrees"
                  onClick={() => setRotationDeg((deg) => (deg + 90) % 360)}
                >
                  <RotateRightIcon fontSize="small" />
                </IconButton>
                <Button
                  size="small"
                  variant={useMasterVariant ? 'contained' : 'outlined'}
                  onClick={() => setUseMasterVariant((v) => !v)}
                >
                  {useMasterVariant ? 'Master Quality' : 'Load Master'}
                </Button>
              </>
            ) : activeDisplayUrl ? (
              <Button
                size="small"
                variant="outlined"
                component="a"
                href={activeDisplayUrl}
                target="_blank"
                rel="noopener noreferrer"
                endIcon={<OpenInNewIcon fontSize="small" />}
              >
                Open PDF Tab
              </Button>
            ) : null}

            <IconButton aria-label="Close document preview" onClick={() => setZoomOpen(false)}>
              <CloseIcon fontSize="small" />
            </IconButton>
          </Stack>
        </DialogTitle>

        <DialogContent sx={{ p: 2, bgcolor: '#F7FAF6' }}>
          {activeDisplayUrl ? (
            activeIsPdf ? (
              <Box
                component="iframe"
                src={activeDisplayUrl}
                title={`Full-screen bill PDF ${activeMeta?.filename ?? request.institutionName}`}
                sx={{
                  width: '100%',
                  height: '78vh',
                  border: '1px solid #DCE9DF',
                  borderRadius: 2,
                  bgcolor: 'background.paper',
                }}
              />
            ) : (
              <Box
                sx={{
                  maxHeight: '80vh',
                  overflow: 'auto',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  p: 1,
                }}
              >
                <Box
                  component="img"
                  src={activeDisplayUrl}
                  alt="Expanded private bill document"
                  sx={{
                    maxHeight: zoomScale === 1 ? '76vh' : 'none',
                    maxWidth: zoomScale === 1 ? '100%' : 'none',
                    transform: `scale(${zoomScale}) rotate(${rotationDeg}deg)`,
                    transformOrigin: 'center center',
                    transition: 'transform 150ms ease',
                    borderRadius: 2,
                  }}
                />
              </Box>
            )
          ) : null}
        </DialogContent>
      </Dialog>
    </Box>
  );
}
