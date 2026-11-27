package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.remote.DocumentUploadHelper
import com.example.data.remote.PreparedDocument
import com.example.data.repository.DownloadedDocument
import com.example.domain.model.RequestImageMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Unified descriptor for local pre-upload attachments or remote private bill documents.
 * Strictly view-only inside the app — never exposes download, save, or external share actions.
 */
data class ViewerDocumentItem(
    val id: String,
    val filename: String,
    val mimeType: String,
    val sizeBytes: Int,
    val pageCount: Int? = null,
    val localBytes: ByteArray? = null
) {
    val isPdf: Boolean
        get() = mimeType.equals(DocumentUploadHelper.MIME_PDF, ignoreCase = true) ||
            filename.endsWith(".pdf", ignoreCase = true)

    companion object {
        fun fromPrepared(doc: PreparedDocument): ViewerDocumentItem = ViewerDocumentItem(
            id = doc.localId,
            filename = doc.filename,
            mimeType = doc.mimeType,
            sizeBytes = doc.sizeBytes,
            pageCount = doc.pageCount,
            localBytes = doc.bytes
        )

        fun fromRemote(meta: RequestImageMeta): ViewerDocumentItem = ViewerDocumentItem(
            id = meta.id,
            filename = meta.filename,
            mimeType = meta.mimeType,
            sizeBytes = meta.sizeBytes,
            pageCount = meta.pdfPageCount,
            localBytes = null
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ViewerDocumentItem) return false
        return id == other.id &&
            filename == other.filename &&
            mimeType == other.mimeType &&
            sizeBytes == other.sizeBytes &&
            pageCount == other.pageCount &&
            (localBytes == null && other.localBytes == null ||
                localBytes != null && other.localBytes != null && localBytes.contentEquals(other.localBytes))
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + filename.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + sizeBytes
        result = 31 * result + (pageCount ?: 0)
        result = 31 * result + (localBytes?.contentHashCode() ?: 0)
        return result
    }
}

private sealed class DocumentLoadState {
    data object Loading : DocumentLoadState()
    data class Ready(val bytes: ByteArray, val effectiveMimeType: String) : DocumentLoadState()
    data class Error(val message: String) : DocumentLoadState()
}

/**
 * Full-screen in-app viewer for JPEG/PNG/WebP images and native PdfRenderer PDFs.
 * - Images: pinch-to-zoom, pan, double-tap zoom/reset, zoom +/- buttons.
 * - PDFs: native android.graphics.pdf.PdfRenderer using a private app cache file that is
 *   automatically deleted when the viewer closes or switches documents.
 * - Multi-attachment navigation strip + Previous/Next buttons.
 * - Strictly NO download, save, or external sharing controls.
 */
@Composable
fun BillDocumentViewerDialog(
    documents: List<ViewerDocumentItem>,
    initialIndex: Int = 0,
    onDismiss: () -> Unit,
    onLoadRemoteDocument: (suspend (ViewerDocumentItem) -> Result<DownloadedDocument>)? = null
) {
    if (documents.isEmpty()) return

    var currentIndex by remember(documents, initialIndex) {
        mutableIntStateOf(initialIndex.coerceIn(0, documents.lastIndex))
    }
    var retryToken by remember { mutableIntStateOf(0) }
    val currentDoc = documents[currentIndex]

    var loadState by remember(currentDoc.id, retryToken) {
        mutableStateOf<DocumentLoadState>(
            if (currentDoc.localBytes != null) {
                val detected = DocumentUploadHelper.detectDocumentMime(currentDoc.localBytes) ?: currentDoc.mimeType
                DocumentLoadState.Ready(currentDoc.localBytes, detected)
            } else {
                DocumentLoadState.Loading
            }
        )
    }

    LaunchedEffect(currentDoc.id, retryToken) {
        if (currentDoc.localBytes != null) {
            val detected = DocumentUploadHelper.detectDocumentMime(currentDoc.localBytes) ?: currentDoc.mimeType
            loadState = DocumentLoadState.Ready(currentDoc.localBytes, detected)
        } else if (onLoadRemoteDocument != null) {
            loadState = DocumentLoadState.Loading
            val result = onLoadRemoteDocument(currentDoc)
            loadState = result.fold(
                onSuccess = { downloaded ->
                    val effectiveMime = DocumentUploadHelper.detectDocumentMime(downloaded.bytes)
                        ?: downloaded.mimeType
                    DocumentLoadState.Ready(downloaded.bytes, effectiveMime)
                },
                onFailure = { err ->
                    DocumentLoadState.Error(err.message ?: "Could not load this bill document.")
                }
            )
        } else {
            loadState = DocumentLoadState.Error("Document source is unavailable.")
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .testTag("bill_document_viewer_dialog"),
            color = Color(0xFF0E1116),
            contentColor = Color.White
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                // Top Bar (strictly view-only: filename, metadata, Close button — no share/download)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF161B22))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (currentDoc.isPdf) Icons.Default.PictureAsPdf else Icons.Default.Image,
                        contentDescription = null,
                        tint = if (currentDoc.isPdf) Color(0xFFFF8A80) else Color(0xFF80CBC4),
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentDoc.filename,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val typeLabel = when {
                            currentDoc.isPdf -> "PDF"
                            currentDoc.mimeType.equals("image/png", true) -> "PNG"
                            currentDoc.mimeType.equals("image/webp", true) -> "WebP"
                            else -> "JPEG"
                        }
                        Text(
                            text = "${currentIndex + 1} of ${documents.size} • $typeLabel • ${DocumentUploadHelper.formatFileSize(currentDoc.sizeBytes)} • View only",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFB0BEC5)
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("viewer_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close document viewer",
                            tint = Color.White
                        )
                    }
                }

                // Main Content Area
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    when (val state = loadState) {
                        is DocumentLoadState.Loading -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = Color(0xFF80CBC4))
                                Text(
                                    text = "Loading private bill document...",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFCFD8DC)
                                )
                            }
                        }

                        is DocumentLoadState.Error -> {
                            Column(
                                modifier = Modifier
                                    .padding(24.dp)
                                    .widthIn(max = 360.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.BrokenImage,
                                    contentDescription = null,
                                    tint = Color(0xFFEF9A9A),
                                    modifier = Modifier.size(48.dp)
                                )
                                Text(
                                    text = "Unable to Display Document",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFCFD8DC),
                                    textAlign = TextAlign.Center
                                )
                                if (onLoadRemoteDocument != null && currentDoc.localBytes == null) {
                                    Button(
                                        onClick = { retryToken++ },
                                        modifier = Modifier.testTag("viewer_retry_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Refresh,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Retry")
                                    }
                                }
                            }
                        }

                        is DocumentLoadState.Ready -> {
                            val isPdfContent = state.effectiveMimeType.equals(
                                DocumentUploadHelper.MIME_PDF,
                                ignoreCase = true
                            ) || DocumentUploadHelper.detectPdfMagicBytes(state.bytes)

                            if (isPdfContent) {
                                NativePdfViewerContent(
                                    documentKey = currentDoc.id,
                                    pdfBytes = state.bytes
                                )
                            } else {
                                ZoomableImageViewerContent(
                                    documentKey = currentDoc.id,
                                    imageBytes = state.bytes
                                )
                            }
                        }
                    }
                }

                // Multi-attachment switcher bar when >1 attachment
                if (documents.size > 1) {
                    Surface(
                        color = Color(0xFF161B22),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(
                                onClick = { if (currentIndex > 0) currentIndex-- },
                                enabled = currentIndex > 0,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("viewer_prev_attachment")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Previous attachment",
                                    tint = if (currentIndex > 0) Color.White else Color(0xFF546E7A)
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                            ) {
                                documents.forEachIndexed { idx, item ->
                                    FilterChip(
                                        selected = idx == currentIndex,
                                        onClick = { currentIndex = idx },
                                        label = {
                                            Text(
                                                text = if (item.isPdf) "PDF ${idx + 1}" else "Img ${idx + 1}",
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (item.isPdf) Icons.Default.PictureAsPdf else Icons.Default.Image,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    )
                                }
                            }

                            IconButton(
                                onClick = { if (currentIndex < documents.lastIndex) currentIndex++ },
                                enabled = currentIndex < documents.lastIndex,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("viewer_next_attachment")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = "Next attachment",
                                    tint = if (currentIndex < documents.lastIndex) Color.White else Color(0xFF546E7A)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableImageViewerContent(
    documentKey: String,
    imageBytes: ByteArray
) {
    var bitmap by remember(documentKey) { mutableStateOf<Bitmap?>(null) }
    var decodeFailed by remember(documentKey) { mutableStateOf(false) }

    LaunchedEffect(documentKey, imageBytes) {
        decodeFailed = false
        val decoded = withContext(Dispatchers.IO) {
            decodeSafeDisplayBitmap(imageBytes, maxDimension = 2048)
        }
        bitmap = decoded
        decodeFailed = decoded == null
    }

    var scale by remember(documentKey) { mutableFloatStateOf(1f) }
    var offset by remember(documentKey) { mutableStateOf(Offset.Zero) }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            decodeFailed -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.BrokenImage,
                        contentDescription = null,
                        tint = Color(0xFFEF9A9A),
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = "This image could not be decoded.",
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "The file may be corrupted or unsupported.",
                        color = Color(0xFFB0BEC5),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            bitmap == null -> {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color(0xFF80CBC4)
                )
            }

            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(documentKey) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.2f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                }
                            )
                        }
                        .pointerInput(documentKey) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                if (nextScale <= 1.01f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    val maxOffsetX = (size.width * (nextScale - 1f)) / 2f
                                    val maxOffsetY = (size.height * (nextScale - 1f)) / 2f
                                    scale = nextScale
                                    offset = Offset(
                                        x = (offset.x + pan.x).coerceIn(-maxOffsetX, maxOffsetX),
                                        y = (offset.y + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                                    )
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = bitmap!!.asImageBitmap(),
                        contentDescription = "Bill image preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            )
                    )
                }

                // Floating zoom controls (accessibility + quick reset)
                ZoomControlOverlay(
                    scale = scale,
                    onZoomOut = {
                        val next = (scale - 0.5f).coerceAtLeast(1f)
                        scale = next
                        if (next <= 1f) offset = Offset.Zero
                    },
                    onZoomIn = { scale = (scale + 0.5f).coerceAtMost(5f) },
                    onReset = {
                        scale = 1f
                        offset = Offset.Zero
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp)
                )
            }
        }
    }
}

/**
 * Native Android PdfRenderer viewer:
 * - Writes PDF bytes into an app-private cache file.
 * - Renders pages on demand on Dispatchers.IO.
 * - Supports page navigation, pinch-to-zoom, pan, double-tap zoom/reset.
 * - Always closes PdfRenderer + ParcelFileDescriptor and deletes the cache file in DisposableEffect.
 */
@Composable
private fun NativePdfViewerContent(
    documentKey: String,
    pdfBytes: ByteArray
) {
    val context = LocalContext.current

    var pageCount by remember(documentKey) { mutableIntStateOf(0) }
    var currentPage by remember(documentKey) { mutableIntStateOf(0) }
    var pageBitmap by remember(documentKey) { mutableStateOf<Bitmap?>(null) }
    var isRendering by remember(documentKey) { mutableStateOf(true) }
    var pdfError by remember(documentKey) { mutableStateOf<String?>(null) }

    var scale by remember(documentKey, currentPage) { mutableFloatStateOf(1f) }
    var offset by remember(documentKey, currentPage) { mutableStateOf(Offset.Zero) }

    // Manage private temp file lifecycle strictly scoped to this Composable
    val tempFile = remember(documentKey, pdfBytes) {
        runCatching {
            File.createTempFile("shyaam_pdf_view_", ".pdf", context.cacheDir).apply {
                writeBytes(pdfBytes)
            }
        }.getOrNull()
    }

    DisposableEffect(tempFile) {
        onDispose {
            runCatching { tempFile?.delete() }
        }
    }

    LaunchedEffect(tempFile, currentPage) {
        if (tempFile == null || !tempFile.exists()) {
            isRendering = false
            pdfError = "Could not prepare private cache file to display this PDF."
            return@LaunchedEffect
        }
        isRendering = true
        pdfError = null
        val renderResult = withContext(Dispatchers.IO) {
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                val total = renderer.pageCount
                if (total <= 0) {
                    return@withContext Result.failure<Pair<Int, Bitmap>>(
                        IllegalStateException("This PDF contains no readable pages.")
                    )
                }
                val safeIndex = currentPage.coerceIn(0, total - 1)
                renderer.openPage(safeIndex).use { page ->
                    val targetWidth = (page.width * 2).coerceIn(720, 2048)
                    val targetHeight = (targetWidth.toFloat() * page.height / page.width.coerceAtLeast(1))
                        .toInt()
                        .coerceIn(400, 3200)
                    val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                    Canvas(bmp).drawColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    Result.success(total to bmp)
                }
            } catch (_: SecurityException) {
                Result.failure(
                    IllegalStateException("This PDF is password-protected and cannot be opened in-app.")
                )
            } catch (_: Exception) {
                Result.failure(
                    IllegalStateException("Corrupted or unreadable PDF document.")
                )
            } finally {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
            }
        }

        renderResult.fold(
            onSuccess = { (total, bmp) ->
                pageCount = total
                if (currentPage >= total) currentPage = (total - 1).coerceAtLeast(0)
                pageBitmap = bmp
                pdfError = null
            },
            onFailure = { err ->
                pageBitmap = null
                pdfError = err.message ?: "Unable to render PDF document."
            }
        )
        isRendering = false
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            when {
                pdfError != null -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.PictureAsPdf,
                            contentDescription = null,
                            tint = Color(0xFFEF9A9A),
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = "Unable to Open PDF",
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = pdfError!!,
                            color = Color(0xFFCFD8DC),
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                isRendering && pageBitmap == null -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(color = Color(0xFF80CBC4))
                        Text("Rendering PDF page...", color = Color(0xFFCFD8DC))
                    }
                }

                pageBitmap != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(documentKey, currentPage) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (scale > 1.2f) {
                                            scale = 1f
                                            offset = Offset.Zero
                                        } else {
                                            scale = 2.2f
                                        }
                                    }
                                )
                            }
                            .pointerInput(documentKey, currentPage) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val nextScale = (scale * zoom).coerceIn(1f, 4f)
                                    if (nextScale <= 1.01f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        val maxOffsetX = (size.width * (nextScale - 1f)) / 2f
                                        val maxOffsetY = (size.height * (nextScale - 1f)) / 2f
                                        scale = nextScale
                                        offset = Offset(
                                            x = (offset.x + pan.x).coerceIn(-maxOffsetX, maxOffsetX),
                                            y = (offset.y + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                                        )
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = pageBitmap!!.asImageBitmap(),
                            contentDescription = "PDF page ${currentPage + 1} of $pageCount",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(12.dp)
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offset.x,
                                    translationY = offset.y
                                )
                        )
                    }

                    ZoomControlOverlay(
                        scale = scale,
                        onZoomOut = {
                            val next = (scale - 0.5f).coerceAtLeast(1f)
                            scale = next
                            if (next <= 1f) offset = Offset.Zero
                        },
                        onZoomIn = { scale = (scale + 0.5f).coerceAtMost(4f) },
                        onReset = {
                            scale = 1f
                            offset = Offset.Zero
                        },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(16.dp)
                    )
                }
            }
        }

        // PDF Page Navigation Bar
        if (pageCount > 0 && pdfError == null) {
            Surface(
                color = Color(0xFF1C232B),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(
                        onClick = { if (currentPage > 0) currentPage-- },
                        enabled = currentPage > 0,
                        modifier = Modifier.testTag("pdf_prev_page_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Previous page",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Prev Page")
                    }

                    Text(
                        text = "Page ${currentPage + 1} of $pageCount",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.testTag("pdf_page_indicator")
                    )

                    TextButton(
                        onClick = { if (currentPage < pageCount - 1) currentPage++ },
                        enabled = currentPage < pageCount - 1,
                        modifier = Modifier.testTag("pdf_next_page_button")
                    ) {
                        Text("Next Page")
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Next page",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomControlOverlay(
    scale: Float,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = Color(0xCC161B22)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        ) {
            IconButton(
                onClick = onZoomOut,
                enabled = scale > 1f,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ZoomOut,
                    contentDescription = "Zoom out",
                    tint = if (scale > 1f) Color.White else Color(0xFF607D8B)
                )
            }
            Text(
                text = "${(scale * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White
            )
            IconButton(
                onClick = onZoomIn,
                enabled = scale < 4f,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ZoomIn,
                    contentDescription = "Zoom in",
                    tint = if (scale < 4f) Color.White else Color(0xFF607D8B)
                )
            }
            if (scale > 1.05f) {
                IconButton(
                    onClick = onReset,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = "Reset zoom",
                        tint = Color(0xFF80CBC4)
                    )
                }
            }
        }
    }
}

/**
 * Compact preview thumbnail for a local PreparedDocument (image thumbnail or PDF badge).
 */
@Composable
fun LocalAttachmentThumbnail(
    document: PreparedDocument,
    modifier: Modifier = Modifier
) {
    if (document.isPdf) {
        Box(
            modifier = modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.errorContainer),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Default.PictureAsPdf,
                    contentDescription = "PDF document",
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = "PDF",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    } else {
        val thumbBitmap by produceState<Bitmap?>(initialValue = null, key1 = document.localId) {
            value = withContext(Dispatchers.IO) {
                decodeSafeDisplayBitmap(document.bytes, maxDimension = 180)
            }
        }
        Box(
            modifier = modifier
                .size(56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (thumbBitmap != null) {
                Image(
                    bitmap = thumbBitmap!!.asImageBitmap(),
                    contentDescription = document.filename,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Image,
                    contentDescription = document.filename,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

private fun decodeSafeDisplayBitmap(bytes: ByteArray, maxDimension: Int): Bitmap? {
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sampleSize = 1
        while ((bounds.outWidth / sampleSize) > maxDimension || (bounds.outHeight / sampleSize) > maxDimension) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()
}
