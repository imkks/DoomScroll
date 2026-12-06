package com.evertrail.doomscroll.engagement

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import com.evertrail.doomscroll.core.notification.MascotNotificationHelper
import com.evertrail.doomscroll.ui.components.MascotMood
import java.io.File
import java.io.FileOutputStream

/**
 * Renders a 1080x1350 Obsidian Sanctuary PNG Reality Check card for viral sharing
 * to Instagram Stories, WhatsApp, or X via FileProvider.
 */
object RealityCheckCardExporter {

    fun renderCardBitmap(
        context: Context,
        rotScore: Int,
        streakDays: Int,
        todayCount: Int,
        dailyGoal: Int,
        weeklyAvg: Int
    ): Bitmap {
        val width = 1080
        val height = 1350
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val mood = MascotMood.resolve(todayCount, dailyGoal)
        val accent = MascotNotificationHelper.accentArgb(mood)

        // 1. OLED Canvas backdrop
        canvas.drawColor(Color.parseColor("#060709"))

        // 2. Subtle atmospheric mood radial glow
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                width / 2f,
                380f,
                520f,
                intArrayOf(
                    Color.argb(72, Color.red(accent), Color.green(accent), Color.blue(accent)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glowPaint)

        // 3. Elevated Obsidian card frame
        val cardRect = RectF(64f, 64f, width - 64f, height - 64f)
        val cardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0D1016")
        }
        val cardStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.argb(95, Color.red(accent), Color.green(accent), Color.blue(accent))
        }
        canvas.drawRoundRect(cardRect, 64f, 64f, cardFill)
        canvas.drawRoundRect(cardRect, 64f, 64f, cardStroke)

        // 4. Mascot artwork
        val mascot = runCatching {
            BitmapFactory.decodeResource(context.resources, mood.drawableRes)
        }.getOrNull()
        if (mascot != null) {
            val scaled = Bitmap.createScaledBitmap(mascot, 360, 360, true)
            canvas.drawBitmap(scaled, (width - 360) / 2f, 150f, null)
            scaled.recycle()
            mascot.recycle()
        }

        // 5. Status pill label
        val statusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 36f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.14f
        }
        canvas.drawText("BRAIN ROT SCORE · ${mood.statusLabel}", width / 2f, 585f, statusPaint)

        // 6. Giant Rot Score
        val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5F7FA")
            textSize = 210f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("$rotScore", width / 2f, 800f, heroPaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8F98A8")
            textSize = 40f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("out of 100", width / 2f, 860f, subPaint)

        // 7. 3-column metrics row
        val dividerY = 955f
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(36, 255, 255, 255)
            strokeWidth = 2f
        }
        canvas.drawLine(128f, dividerY, width - 128f, dividerY, linePaint)

        val metricValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5F7FA")
            textSize = 58f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val metricLblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8F98A8")
            textSize = 26f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }

        val cols = listOf(
            Triple(270f, "$todayCount", "REELS TODAY"),
            Triple(540f, "${streakDays}d", "STREAK"),
            Triple(810f, "$weeklyAvg", "AVG / DAY")
        )
        cols.forEach { (cx, value, label) ->
            metricValPaint.color = if (label == "STREAK") Color.parseColor("#3CF2A4") else Color.parseColor("#F5F7FA")
            canvas.drawText(value, cx, 1060f, metricValPaint)
            canvas.drawText(label, cx, 1110f, metricLblPaint)
        }

        // 8. Brand watermark footer
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#565E6E")
            textSize = 32f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.12f
        }
        canvas.drawText("DOOMSCROLL · SHIELD YOUR ATTENTION", width / 2f, 1235f, brandPaint)

        return bitmap
    }

    fun exportAndShare(
        context: Context,
        rotScore: Int,
        streakDays: Int,
        todayCount: Int,
        dailyGoal: Int,
        weeklyAvg: Int
    ) {
        val mood = MascotMood.resolve(todayCount, dailyGoal)
        val caption = "My DoomScroll Reality Check: $rotScore/100 (${mood.statusLabel}) · ${streakDays}d streak · $todayCount reels today."

        val sharedUri = runCatching {
            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
            val file = File(dir, "doomscroll_reality_check.png")
            val bitmap = renderCardBitmap(
                context = context,
                rotScore = rotScore,
                streakDays = streakDays,
                todayCount = todayCount,
                dailyGoal = dailyGoal,
                weeklyAvg = weeklyAvg
            )
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            bitmap.recycle()
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()

        val sendIntent = if (sharedUri != null) {
            Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, sharedUri)
                putExtra(Intent.EXTRA_TEXT, caption)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, caption)
            }
        }
        context.startActivity(Intent.createChooser(sendIntent, "Share Reality Check"))
    }
}
