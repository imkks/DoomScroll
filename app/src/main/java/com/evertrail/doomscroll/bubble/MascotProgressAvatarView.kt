package com.evertrail.doomscroll.bubble

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import com.evertrail.doomscroll.core.notification.MascotNotificationHelper
import com.evertrail.doomscroll.ui.components.MascotMood

/**
 * Compact circular mascot avatar with a live Canvas quota progress ring drawn around it,
 * matching the V2 Obsidian floating counter pill design.
 */
class MascotProgressAvatarView(context: Context) : FrameLayout(context) {

    private val density = resources.displayMetrics.density
    private val strokePx = 2.4f * density

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        color = Color.argb(46, 255, 255, 255)
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        strokeCap = Paint.Cap.ROUND
        color = MascotNotificationHelper.accentArgb(MascotMood.FRESH)
    }

    private val arcRect = RectF()
    private val mascotView: ImageView

    private var progressFraction: Float = 0.08f

    init {
        setWillNotDraw(false)
        val inset = (4 * density).toInt()
        mascotView = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            ).apply {
                setMargins(inset, inset, inset, inset)
            }
        }
        addView(mascotView)
    }

    fun bind(mood: MascotMood, progress: Float) {
        mascotView.setImageResource(mood.drawableRes)
        progressPaint.color = MascotNotificationHelper.accentArgb(mood)
        progressFraction = progress.coerceIn(0.06f, 1f)
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val half = strokePx / 2f + density
        arcRect.set(half, half, width - half, height - half)
        canvas.drawOval(arcRect, trackPaint)
        canvas.drawArc(arcRect, -90f, 360f * progressFraction, false, progressPaint)
    }
}
