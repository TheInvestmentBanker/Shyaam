import { NextResponse } from 'next/server';
import { z } from 'zod';
import { proxyPrivateImageFromBackend } from '@/lib/backend-client';

const uuidSchema = z.string().uuid();
const ALLOWED_VARIANTS = new Set(['display', 'thumbnail', 'master']);

export async function GET(
  request: Request,
  context: { params: Promise<{ id: string; imageId: string }> }
) {
  const { id, imageId } = await context.params;
  if (!uuidSchema.safeParse(id).success || !uuidSchema.safeParse(imageId).success) {
    return NextResponse.json(
      { error: { code: 'INVALID_ID', message: 'Invalid image or request identifier.' } },
      { status: 400 }
    );
  }

  const { searchParams } = new URL(request.url);
  const rawVariant = searchParams.get('variant')?.toLowerCase().trim() || '';
  const variantQs = ALLOWED_VARIANTS.has(rawVariant) ? `?variant=${rawVariant}` : '';

  return proxyPrivateImageFromBackend(
    `/v1/requests/${id}/images/${imageId}${variantQs}`,
    { requiredPermission: 'inspect_bill_documents' }
  );
}
