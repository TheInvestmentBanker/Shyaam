package com.example.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.example.domain.model.RequestImageMeta
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.Locale
import java.util.UUID

data class PreparedDocument(
    val filename: String,
    val mimeType: String,
    val bytes: ByteArray,
    val pageCount: Int? = null,
    val localId: String = UUID.randomUUID().toString()
) {
    val isPdf: Boolean
        get() = mimeType.equals(DocumentUploadHelper.MIME_PDF, ignoreCase = true)

    val isImage: Boolean
        get() = mimeType.startsWith("image/", ignoreCase = true)

    val sizeBytes: Int
        get() = bytes.size

    fun toMultipartPart(fieldName: String = "images"): MultipartBody.Part {
        val body = bytes.toRequestBody(mimeType.toMediaTypeOrNull())
        return MultipartBody.Part.createFormData(fieldName, filename, body)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PreparedDocument) return false
        return filename == other.filename &&
            mimeType == other.mimeType &&
            pageCount == other.pageCount &&
            bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = filename.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + (pageCount ?: 0)
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

/**
 * Zero-permission attachment validation & preparation helper for bill images and PDFs.
 *
 * - Uses Android Photo Picker (PickMultipleVisualMedia) and Storage Access Framework (OpenDocument).
 * - Never requests READ_EXTERNAL_STORAGE, READ_MEDIA_IMAGES, or READ_MEDIA_VIDEO.
 * - Preserves [detectImageMime] and [validateImageBytes] as strictly image-only (JPEG/PNG/WebP)
 *   for backward compatibility with existing contract tests.
 * - Provides [detectDocumentMime], [validateDocumentBytes], [validatePdfPageCount],
 *   [validateAttachmentQuotas], and [prepareDocumentFromUri] supporting up to 4 attachments
 *   (max 3 images + max 1 PDF, max 5 MB per file, 1-10 pages per PDF).
 */
object DocumentUploadHelper {
    const val MAX_UPLOAD_BYTES = 5 * 1024 * 1024 // 5 MB per file
    const val MAX_IMAGES_PER_REQUEST = 7 // Preserved for existing backend/test contract compatibility
    const val MAX_ATTACHMENTS_PER_REQUEST = 4
    const val MAX_IMAGE_ATTACHMENTS = 3
    const val MAX_PDF_ATTACHMENTS = 1
    const val MIN_PDF_PAGES = 1
    const val MAX_PDF_PAGES = 10
    const val MIME_PDF = "application/pdf"

    private const val MAX_RAW_IMAGE_READ_BYTES = 20 * 1024 * 1024 // Bounded read before compression

    val ALLOWED_IMAGE_MIMES = setOf("image/jpeg", "image/png", "image/webp")
    val ALLOWED_DOCUMENT_MIMES = setOf("image/jpeg", "image/png", "image/webp", MIME_PDF)

    private val VALID_JPEG_MARKERS = setOf(
        0xc0, 0xc1, 0xc2, 0xc3, 0xc4, 0xdb, 0xdd,
        0xe0, 0xe1, 0xe2, 0xe3, 0xe4, 0xe5, 0xe6, 0xe7,
        0xe8, 0xe9, 0xea, 0xeb, 0xec, 0xed, 0xee, 0xef,
        0xfe
    )

    /**
     * Strictly detects genuine JPEG, PNG, or WebP magic bytes.
     * Intentionally rejects PDFs, videos, scripts, and archives.
     */
    fun detectImageMime(bytes: ByteArray): String? {
        if (bytes.size < 16) return null
        val b0 = bytes[0].toInt() and 0xff
        val b1 = bytes[1].toInt() and 0xff
        val b2 = bytes[2].toInt() and 0xff
        val b3 = bytes[3].toInt() and 0xff

        // JPEG: FF D8 FF + valid segment marker
        if (b0 == 0xff && b1 == 0xd8 && b2 == 0xff && b3 in VALID_JPEG_MARKERS) {
            return "image/jpeg"
        }

        // PNG: 8-byte signature + IHDR chunk
        if (
            b0 == 0x89 && b1 == 0x50 && b2 == 0x4e && b3 == 0x47 &&
            (bytes[4].toInt() and 0xff) == 0x0d &&
            (bytes[5].toInt() and 0xff) == 0x0a &&
            (bytes[6].toInt() and 0xff) == 0x1a &&
            (bytes[7].toInt() and 0xff) == 0x0a &&
            bytes[12].toInt().toChar() == 'I' &&
            bytes[13].toInt().toChar() == 'H' &&
            bytes[14].toInt().toChar() == 'D' &&
            bytes[15].toInt().toChar() == 'R'
        ) {
            return "image/png"
        }

        // WebP: RIFF....WEBP + VP8 / VP8L / VP8X
        val riff = String(bytes, 0, 4, Charsets.US_ASCII)
        val webp = String(bytes, 8, 4, Charsets.US_ASCII)
        val chunk = String(bytes, 12, 4, Charsets.US_ASCII)
        if (riff == "RIFF" && webp == "WEBP" && (chunk == "VP8 " || chunk == "VP8L" || chunk == "VP8X")) {
            return "image/webp"
        }

        return null
    }

    /**
     * Inspects actual file bytes for a genuine PDF header (`%PDF-1.x` or `%PDF-2.x`).
     */
    fun detectPdfMagicBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        val header = String(bytes, 0, 8, Charsets.US_ASCII)
        if (!header.startsWith("%PDF-")) return false
        val major = header[5]
        val dot = header[6]
        val minor = header[7]
        return (major == '1' || major == '2') && dot == '.' && minor in '0'..'9'
    }

    /**
     * Detects genuine JPEG, PNG, WebP, or PDF content using magic bytes (never extension alone).
     */
    fun detectDocumentMime(bytes: ByteArray): String? {
        detectImageMime(bytes)?.let { return it }
        if (detectPdfMagicBytes(bytes)) return MIME_PDF
        return null
    }

    /**
     * Validates a PDF page count against Shyaam's 1..10 page limit.
     */
    fun validatePdfPageCount(pageCount: Int): Result<Int> {
        return when {
            pageCount < MIN_PDF_PAGES -> Result.failure(
                IllegalArgumentException("PDF document has no readable pages. Please select a valid PDF with $MIN_PDF_PAGES to $MAX_PDF_PAGES pages.")
            )
            pageCount > MAX_PDF_PAGES -> Result.failure(
                IllegalArgumentException("PDF has $pageCount pages. Maximum allowed is $MAX_PDF_PAGES pages per bill PDF.")
            )
            else -> Result.success(pageCount)
        }
    }

    /**
     * Enforces attachment-count limits across local pending selections and already-uploaded files:
     * - Maximum 4 attachments total
     * - Maximum 3 images
     * - Maximum 1 PDF
     */
    fun validateAttachmentQuotas(
        existingLocal: List<PreparedDocument>,
        candidate: PreparedDocument,
        existingRemote: List<RequestImageMeta> = emptyList()
    ): Result<Unit> {
        val totalCount = existingLocal.size + existingRemote.size
        if (totalCount >= MAX_ATTACHMENTS_PER_REQUEST) {
            return Result.failure(
                IllegalArgumentException(
                    "Maximum $MAX_ATTACHMENTS_PER_REQUEST attachments allowed per request (up to $MAX_IMAGE_ATTACHMENTS images and $MAX_PDF_ATTACHMENTS PDF)."
                )
            )
        }
        val imageCount = existingLocal.count { it.isImage } +
            existingRemote.count { it.mimeType.startsWith("image/", ignoreCase = true) }
        val pdfCount = existingLocal.count { it.isPdf } +
            existingRemote.count { it.mimeType.equals(MIME_PDF, ignoreCase = true) }

        if (candidate.isPdf && pdfCount >= MAX_PDF_ATTACHMENTS) {
            return Result.failure(
                IllegalArgumentException("You can attach at most $MAX_PDF_ATTACHMENTS PDF bill document per request.")
            )
        }
        if (candidate.isImage && imageCount >= MAX_IMAGE_ATTACHMENTS) {
            return Result.failure(
                IllegalArgumentException("You can attach at most $MAX_IMAGE_ATTACHMENTS bill images per request.")
            )
        }
        return Result.success(Unit)
    }

    /**
     * Preserved strictly image-only validator (rejects PDFs, videos, oversized, and spoofed files).
     */
    fun validateImageBytes(
        rawBytes: ByteArray,
        declaredMime: String?,
        originalFilename: String = "bill_image.jpg"
    ): Result<PreparedDocument> {
        if (rawBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Selected image file is empty."))
        }
        if (declaredMime != null && declaredMime.startsWith("video/", ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Video uploads are not supported. Please choose JPEG, PNG, or WebP images."))
        }
        if (declaredMime != null && declaredMime !in ALLOWED_IMAGE_MIMES && declaredMime != "application/octet-stream") {
            return Result.failure(
                IllegalArgumentException("Only JPEG, PNG, or WebP bill images are supported (up to $MAX_IMAGES_PER_REQUEST images, max 5 MB each).")
            )
        }
        if (rawBytes.size > MAX_UPLOAD_BYTES) {
            return Result.failure(IllegalArgumentException("Each bill image must be 5 MB or smaller."))
        }
        val detectedMime = detectImageMime(rawBytes)
            ?: return Result.failure(
                IllegalArgumentException("Unsupported or corrupted image file. Please select a valid JPEG, PNG, or WebP image.")
            )
        val ext = extensionForMime(detectedMime)
        val finalName = sanitizeFilename(originalFilename, ext, defaultBase = "bill_image")
        return Result.success(PreparedDocument(finalName, detectedMime, rawBytes))
    }

    /**
     * Validates bill document bytes (JPEG, PNG, WebP images OR PDF documents) using magic bytes,
     * 5 MB file size limit, and optional PDF page-count bounds (1..10 pages).
     */
    fun validateDocumentBytes(
        rawBytes: ByteArray,
        declaredMime: String?,
        originalFilename: String = "bill_document",
        pdfPageCount: Int? = null
    ): Result<PreparedDocument> {
        if (rawBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Selected file is empty."))
        }
        if (declaredMime != null && declaredMime.startsWith("video/", ignoreCase = true)) {
            return Result.failure(
                IllegalArgumentException("Videos are not supported. Select JPEG, PNG, WebP images or a PDF bill.")
            )
        }
        if (rawBytes.size > MAX_UPLOAD_BYTES) {
            return Result.failure(
                IllegalArgumentException("File exceeds the 5 MB limit (${formatFileSize(rawBytes.size)}). Please choose a smaller file.")
            )
        }
        val detectedMime = detectDocumentMime(rawBytes)
            ?: return Result.failure(
                IllegalArgumentException("Unsupported or corrupted file. Only genuine JPEG, PNG, WebP images and PDF bills are accepted.")
            )

        if (detectedMime == MIME_PDF) {
            if (pdfPageCount != null) {
                val pageCheck = validatePdfPageCount(pdfPageCount)
                if (pageCheck.isFailure) return Result.failure(pageCheck.exceptionOrNull()!!)
            }
            val finalName = sanitizeFilename(originalFilename, ".pdf", defaultBase = "bill_document")
            return Result.success(
                PreparedDocument(
                    filename = finalName,
                    mimeType = MIME_PDF,
                    bytes = rawBytes,
                    pageCount = pdfPageCount
                )
            )
        }

        val ext = extensionForMime(detectedMime)
        val finalName = sanitizeFilename(originalFilename, ext, defaultBase = "bill_image")
        return Result.success(
            PreparedDocument(
                filename = finalName,
                mimeType = detectedMime,
                bytes = rawBytes,
                pageCount = null
            )
        )
    }

    /**
     * Preserved image-only URI preparation helper.
     */
    fun prepareFromUri(context: Context, uri: Uri): Result<PreparedDocument> {
        return try {
            val resolver = context.contentResolver
            val rawMime = resolver.getType(uri)
            if (rawMime != null && rawMime.startsWith("video/", ignoreCase = true)) {
                return Result.failure(
                    IllegalArgumentException("Videos are not allowed. Please select JPEG, PNG, or WebP bill images only.")
                )
            }
            if (rawMime != null && rawMime !in ALLOWED_IMAGE_MIMES) {
                return Result.failure(
                    IllegalArgumentException("Only JPEG, PNG, or WebP bill images are allowed.")
                )
            }

            val filename = resolveDisplayName(context, uri) ?: "bill_image.jpg"
            val rawBytes = resolver.openInputStream(uri)?.use { readBytesBounded(it, MAX_RAW_IMAGE_READ_BYTES) }
                ?: return Result.failure(IllegalArgumentException("Could not read the selected image."))

            if (rawBytes.isEmpty()) {
                return Result.failure(IllegalArgumentException("Selected image file is empty."))
            }

            // Compress large camera photos into crisp readable JPEG <= 5 MB
            val finalBytes = if (rawBytes.size > 1_200_000) {
                compressImage(rawBytes)
            } else {
                rawBytes
            }
            val effectiveMime = if (finalBytes !== rawBytes) "image/jpeg" else rawMime
            validateImageBytes(finalBytes, effectiveMime, filename)
        } catch (e: SecurityException) {
            Result.failure(IllegalArgumentException("Selected image is no longer accessible. Please pick it again."))
        } catch (e: Exception) {
            Result.failure(Exception("Failed to prepare bill image: ${e.message ?: "unknown error"}"))
        }
    }

    /**
     * Prepares either a bill image (JPEG/PNG/WebP via Photo Picker) or a bill PDF (via SAF OpenDocument).
     * Validates magic bytes, 5 MB file limit, and native PdfRenderer integrity + 1..10 page count for PDFs.
     * Cleans up any temporary cache file immediately.
     */
    fun prepareDocumentFromUri(context: Context, uri: Uri): Result<PreparedDocument> {
        return try {
            val resolver = context.contentResolver
            val rawMime = resolver.getType(uri)
            if (rawMime != null && rawMime.startsWith("video/", ignoreCase = true)) {
                return Result.failure(
                    IllegalArgumentException("Videos are not allowed. Select JPEG, PNG, WebP images or a PDF bill.")
                )
            }

            val filename = resolveDisplayName(context, uri)
                ?: if (rawMime.equals(MIME_PDF, ignoreCase = true)) "bill_document.pdf" else "bill_image.jpg"
            val declaredSize = resolveFileSize(context, uri)
            val isLikelyPdf = rawMime.equals(MIME_PDF, ignoreCase = true) ||
                filename.endsWith(".pdf", ignoreCase = true)

            if (isLikelyPdf && declaredSize != null && declaredSize > MAX_UPLOAD_BYTES) {
                return Result.failure(
                    IllegalArgumentException("PDF file exceeds the 5 MB limit (${formatFileSize(declaredSize.toInt())}).")
                )
            }

            val readCap = if (isLikelyPdf) MAX_UPLOAD_BYTES + 1 else MAX_RAW_IMAGE_READ_BYTES
            val rawBytes = resolver.openInputStream(uri)?.use { readBytesBounded(it, readCap) }
                ?: return Result.failure(IllegalArgumentException("Could not open the selected file. Please choose another file."))

            if (rawBytes.isEmpty()) {
                return Result.failure(IllegalArgumentException("Selected file is empty."))
            }

            // Detect actual file type from magic bytes regardless of extension
            if (detectPdfMagicBytes(rawBytes)) {
                if (rawBytes.size > MAX_UPLOAD_BYTES) {
                    return Result.failure(
                        IllegalArgumentException("PDF file exceeds the 5 MB limit.")
                    )
                }
                val pageCountResult = inspectPdfPageCount(context, rawBytes)
                val pageCount = pageCountResult.getOrElse { return Result.failure(it) }
                return validateDocumentBytes(
                    rawBytes = rawBytes,
                    declaredMime = MIME_PDF,
                    originalFilename = filename,
                    pdfPageCount = pageCount
                )
            }

            val detectedImageMime = detectImageMime(rawBytes)
            if (detectedImageMime != null) {
                val finalBytes = if (rawBytes.size > 1_200_000) {
                    compressImage(rawBytes)
                } else {
                    rawBytes
                }
                val effectiveMime = if (finalBytes !== rawBytes) "image/jpeg" else detectedImageMime
                return validateDocumentBytes(
                    rawBytes = finalBytes,
                    declaredMime = effectiveMime,
                    originalFilename = filename,
                    pdfPageCount = null
                )
            }

            Result.failure(
                IllegalArgumentException("Unsupported or corrupted file. Select a genuine JPEG, PNG, WebP image or PDF document.")
            )
        } catch (_: SecurityException) {
            Result.failure(IllegalArgumentException("Could not access the selected file. Please pick it again."))
        } catch (e: OutOfMemoryError) {
            Result.failure(IllegalArgumentException("File is too large to process on this device. Please choose a file under 5 MB."))
        } catch (e: Exception) {
            Result.failure(Exception("Could not process selected file: ${e.message ?: "unknown error"}"))
        }
    }

    /**
     * Validates a PDF using Android's native [PdfRenderer] via a private temporary cache file
     * and deletes the cache file immediately in `finally`.
     */
    fun inspectPdfPageCount(context: Context, pdfBytes: ByteArray): Result<Int> {
        var tempFile: File? = null
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        return try {
            tempFile = File.createTempFile("shyaam_pdf_check_", ".pdf", context.cacheDir)
            tempFile.writeBytes(pdfBytes)
            pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val count = renderer.pageCount
            validatePdfPageCount(count)
        } catch (_: SecurityException) {
            Result.failure(
                IllegalArgumentException("Password-protected PDFs are not supported. Please attach an unlocked PDF bill.")
            )
        } catch (_: Exception) {
            Result.failure(
                IllegalArgumentException("Corrupted or unreadable PDF file. Please verify the PDF and try again.")
            )
        } finally {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
            runCatching { tempFile?.delete() }
        }
    }

    fun formatFileSize(sizeBytes: Int): String {
        if (sizeBytes < 1024) return "$sizeBytes B"
        val kb = sizeBytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.US, "%.2f MB", mb)
    }

    private fun extensionForMime(mime: String): String = when (mime.lowercase(Locale.US)) {
        "image/png" -> ".png"
        "image/webp" -> ".webp"
        MIME_PDF -> ".pdf"
        else -> ".jpg"
    }

    private fun sanitizeFilename(originalFilename: String, ext: String, defaultBase: String): String {
        val safeBase = originalFilename
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .trimStart('.')
            .take(80)
            .ifBlank { "$defaultBase$ext" }
        return if (safeBase.endsWith(ext, ignoreCase = true)) {
            safeBase
        } else {
            "${safeBase.substringBeforeLast('.')}$ext"
        }
    }

    private fun readBytesBounded(input: InputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = input.read(chunk)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException("File exceeds the 5 MB upload limit.")
            }
            buffer.write(chunk, 0, read)
        }
        return buffer.toByteArray()
    }

    private fun compressImage(rawBytes: ByteArray): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return rawBytes
        var sampleSize = 1
        while ((bounds.outWidth / sampleSize) > 1920 || (bounds.outHeight / sampleSize) > 1920) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
            ?: return rawBytes

        val out = ByteArrayOutputStream()
        var quality = 85
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        while (out.size() > MAX_UPLOAD_BYTES && quality > 40) {
            out.reset()
            quality -= 15
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
        }
        bitmap.recycle()
        return out.toByteArray()
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    private fun resolveFileSize(context: Context, uri: Uri): Long? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
                }
        }.getOrNull()
    }
}
