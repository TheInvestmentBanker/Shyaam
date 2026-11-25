package com.example.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream

data class PreparedDocument(
    val filename: String,
    val mimeType: String,
    val bytes: ByteArray
) {
    fun toMultipartPart(fieldName: String = "images"): MultipartBody.Part {
        val body = bytes.toRequestBody(mimeType.toMediaTypeOrNull())
        return MultipartBody.Part.createFormData(fieldName, filename, body)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PreparedDocument) return false
        return filename == other.filename && mimeType == other.mimeType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = filename.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

/**
 * Zero-permission Android Photo Picker helper for bill image attachments.
 * Strictly enforces JPEG, PNG, and WebP images only (no video, no PDF),
 * maximum 7 images per request, maximum 5 MB per image, and magic-byte header verification.
 * Never requests READ_EXTERNAL_STORAGE or READ_MEDIA_IMAGES.
 */
object DocumentUploadHelper {
    const val MAX_UPLOAD_BYTES = 5 * 1024 * 1024 // 5 MB per image
    const val MAX_IMAGES_PER_REQUEST = 7
    val ALLOWED_IMAGE_MIMES = setOf("image/jpeg", "image/png", "image/webp")

    private val VALID_JPEG_MARKERS = setOf(
        0xc0, 0xc1, 0xc2, 0xc3, 0xc4, 0xdb, 0xdd,
        0xe0, 0xe1, 0xe2, 0xe3, 0xe4, 0xe5, 0xe6, 0xe7,
        0xe8, 0xe9, 0xea, 0xeb, 0xec, 0xed, 0xee, 0xef,
        0xfe
    )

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
        val ext = when (detectedMime) {
            "image/png" -> ".png"
            "image/webp" -> ".webp"
            else -> ".jpg"
        }
        val safeBase = originalFilename
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .trimStart('.')
            .take(80)
            .ifBlank { "bill_image$ext" }
        val finalName = if (safeBase.endsWith(ext, ignoreCase = true)) safeBase else "${safeBase.substringBeforeLast('.')}$ext"
        return Result.success(PreparedDocument(finalName, detectedMime, rawBytes))
    }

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
            val rawBytes = resolver.openInputStream(uri)?.use { it.readBytes() }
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
        } catch (e: Exception) {
            Result.failure(Exception("Failed to prepare bill image: ${e.message ?: "unknown error"}"))
        }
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
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }
}
