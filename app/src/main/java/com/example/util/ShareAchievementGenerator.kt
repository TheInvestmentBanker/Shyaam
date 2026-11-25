package com.example.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.domain.model.LeaderboardEntry
import java.io.File
import java.io.FileOutputStream
import java.text.NumberFormat
import java.util.Locale

object ShareAchievementGenerator {

    /**
     * Generates a high-resolution, branded 1080x1350 achievement image.
     * Contains zero private beneficiary data.
     */
    fun generateAchievementBitmap(
        context: Context,
        entry: LeaderboardEntry
    ): Bitmap {
        val width = 1080
        val height = 1350
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 1. Warm White background (#F7FAF6)
        canvas.drawColor(Color.parseColor("#F7FAF6"))

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // 2. Decorative Top Gradient Card Header
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 1080f, 380f,
                Color.parseColor("#1E4933"),
                Color.parseColor("#285B40"),
                Shader.TileMode.CLAMP
            )
        }
        val headerRect = RectF(0f, 0f, 1080f, 380f)
        canvas.drawRect(headerRect, headerPaint)

        // Decorative subtle soft mint curve
        val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E5F3E8")
        }
        val arcRect = RectF(-100f, 340f, 1180f, 430f)
        canvas.drawOval(arcRect, wavePaint)

        // 3. Shyaam Brand Logo & Tagline on Header
        paint.color = Color.WHITE
        paint.textSize = 58f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("SHYAAM", 540f, 140f, paint)

        paint.textSize = 28f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        paint.color = Color.parseColor("#E5F3E8")
        canvas.drawText("Connecting people. Inspiring humanity.", 540f, 190f, paint)

        // Leaf / Heart indicator badge
        paint.color = Color.parseColor("#42A866")
        paint.textSize = 24f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val pillRect = RectF(340f, 230f, 740f, 280f)
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#153826")
        }
        canvas.drawRoundRect(pillRect, 25f, 25f, pillPaint)
        paint.color = Color.parseColor("#A8E5BA")
        canvas.drawText("Community Recognition", 540f, 264f, paint)

        // 4. White Card Surface Container
        val cardRect = RectF(60f, 380f, 1020f, 1160f)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            setShadowLayer(16f, 0f, 8f, Color.parseColor("#1A28352D"))
        }
        canvas.drawRoundRect(cardRect, 32f, 32f, cardPaint)

        // Soft Border for Card
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DCE9DF")
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(cardRect, 32f, 32f, borderPaint)

        // 5. Rank Medal / Badge
        val rankColor = when (entry.rank) {
            1 -> Color.parseColor("#D99B35") // Gold
            2 -> Color.parseColor("#8E9DA2") // Silver
            3 -> Color.parseColor("#B87333") // Bronze
            else -> Color.parseColor("#267A49")
        }

        val medalBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = rankColor
        }
        canvas.drawCircle(540f, 480f, 55f, medalBgPaint)

        val medalInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
        }
        canvas.drawCircle(540f, 480f, 46f, medalInnerPaint)

        paint.color = rankColor
        paint.textSize = 42f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("#${entry.rank}", 540f, 495f, paint)

        // Rank Title
        paint.color = Color.parseColor("#28352D")
        paint.textSize = 34f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val rankTitle = when (entry.rank) {
            1 -> "TOP COMMUNITY CHAMPION"
            2 -> "2ND PLACE RECOGNITION"
            3 -> "3RD PLACE RECOGNITION"
            else -> "TOP CONTRIBUTOR"
        }
        canvas.drawText(rankTitle, 540f, 580f, paint)

        // Donor Display Name (or "Anonymous Supporter")
        val displayName = if (entry.isAnonymous) "Anonymous Supporter" else entry.displayName
        paint.color = Color.parseColor("#285B40")
        paint.textSize = 50f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText(displayName, 540f, 650f, paint)

        // Scope & Category label
        paint.color = Color.parseColor("#53675A")
        paint.textSize = 28f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        val scopeLabel = "${entry.geographicalScope} Leaderboard • ${entry.rankingPeriod}"
        canvas.drawText(scopeLabel, 540f, 700f, paint)

        // Decorative Separator Line
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E5F3E8")
            strokeWidth = 3f
        }
        canvas.drawLine(160f, 740f, 920f, 740f, linePaint)

        // 6. Impact Stats (Boxes)
        val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F7FAF6")
        }
        val statBox1 = RectF(120f, 770f, 520f, 920f)
        val statBox2 = RectF(560f, 770f, 960f, 920f)
        canvas.drawRoundRect(statBox1, 20f, 20f, boxPaint)
        canvas.drawRoundRect(statBox2, 20f, 20f, boxPaint)
        canvas.drawRoundRect(statBox1, 20f, 20f, borderPaint)
        canvas.drawRoundRect(statBox2, 20f, 20f, borderPaint)

        // Box 1: Families Helped
        paint.color = Color.parseColor("#267A49")
        paint.textSize = 56f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText("${entry.beneficiariesHelped}", 320f, 840f, paint)

        paint.color = Color.parseColor("#53675A")
        paint.textSize = 24f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        canvas.drawText("Families Helped", 320f, 885f, paint)

        // Box 2: Mutually Confirmed Assistance Records
        paint.color = Color.parseColor("#285B40")
        paint.textSize = 56f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText("${entry.completedCount}", 760f, 840f, paint)

        paint.color = Color.parseColor("#53675A")
        paint.textSize = 24f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        canvas.drawText("Confirmed Records", 760f, 885f, paint)

        // Confirmed Assistance Value Row (Accurately labeled)
        if (entry.confirmedAmount > 0) {
            val currencyFormatter = NumberFormat.getCurrencyInstance(Locale("en", "IN"))
            val formattedAmount = currencyFormatter.format(entry.confirmedAmount).substringBefore(".")
            paint.color = Color.parseColor("#28352D")
            paint.textSize = 28f
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            canvas.drawText("Directly Settled Bills: $formattedAmount", 540f, 975f, paint)

            paint.color = Color.parseColor("#84968A")
            paint.textSize = 20f
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            canvas.drawText("Mutually confirmed with beneficiaries • Non-custodial", 540f, 1010f, paint)
        }

        // Tagline quote
        paint.color = Color.parseColor("#267A49")
        paint.textSize = 34f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        canvas.drawText("“A little help can bring big change”", 540f, 1080f, paint)

        // 7. Footer Branding & Verification
        paint.color = Color.parseColor("#53675A")
        paint.textSize = 24f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        canvas.drawText("Shyaam • Community Recognition & Mutual Assistance", 540f, 1220f, paint)

        paint.color = Color.parseColor("#84968A")
        paint.textSize = 20f
        canvas.drawText("100% Direct Peer-to-Peer Help • Zero Platform Fees • shyaam.org", 540f, 1260f, paint)

        return bitmap
    }

    /**
     * Saves the bitmap to the app cache directory under 'achievements'
     * and returns the content URI via FileProvider.
     */
    fun saveBitmapToCache(context: Context, bitmap: Bitmap, fileName: String = "shyaam_achievement_${System.currentTimeMillis()}.png"): Uri? {
        return try {
            val achievementsDir = File(context.cacheDir, "achievements")
            if (!achievementsDir.exists()) {
                achievementsDir.mkdirs()
            }
            val imageFile = File(achievementsDir, fileName)
            FileOutputStream(imageFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
            }
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                imageFile
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /**
     * Launches the native Android Sharesheet with the generated image and text.
     */
    fun launchShareSheet(
        context: Context,
        imageUri: Uri,
        entry: LeaderboardEntry
    ) {
        val donorName = if (entry.isAnonymous) "A dedicated supporter" else entry.displayName
        val shareText = """
            🏆 Proud to be recognised on the Shyaam Community Leaderboard!
            
            Rank #${entry.rank} in ${entry.geographicalScope} (${entry.rankingPeriod})
            • ${entry.beneficiariesHelped} Families helped directly
            • ${entry.completedCount} Mutually confirmed assistance records
            
            "A little help can bring big change."
            Join us in making a real difference: shyaam.org
        """.trimIndent()

        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, imageUri)
            putExtra(Intent.EXTRA_TEXT, shareText)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        val chooser = Intent.createChooser(shareIntent, "Share Community Achievement")
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    /**
     * Saves image to device gallery (Pictures/Shyaam) or displays feedback.
     */
    fun saveImageToGallery(context: Context, bitmap: Bitmap) {
        try {
            val filename = "Shyaam_Achievement_${System.currentTimeMillis()}.png"
            val fos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = context.contentResolver
                val contentValues = android.content.ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Shyaam")
                }
                val imageUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                imageUri?.let { resolver.openOutputStream(it) }
            } else {
                val imagesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).toString() + "/Shyaam"
                val file = File(imagesDir)
                if (!file.exists()) file.mkdir()
                val image = File(imagesDir, filename)
                FileOutputStream(image)
            }

            fos?.use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                it.flush()
            }
            Toast.makeText(context, "Achievement image saved to Pictures/Shyaam", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(context, "Saved to cache", Toast.LENGTH_SHORT).show()
        }
    }
}
