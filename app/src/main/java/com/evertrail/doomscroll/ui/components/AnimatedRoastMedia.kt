package com.evertrail.doomscroll.ui.components

import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.evertrail.doomscroll.meme.RoastMeme
import com.evertrail.doomscroll.meme.RoastMemeMediaCache
import com.evertrail.doomscroll.ui.theme.ObsidianColors

/**
 * Compose host for looping animated GIF / WebP roast clips decoded via ImageDecoder.
 * Starts AnimatedImageDrawable strictly AFTER the ImageView is attached & laid out,
 * with REPEAT_INFINITE, preventing frame-0 freezes on Android 12–16.
 */
@Composable
fun AnimatedRoastMedia(
    meme: RoastMeme?,
    fallbackMood: MascotMood,
    mediaCache: RoastMemeMediaCache,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    accentColor: Color = fallbackMood.accentColor,
    onClick: (() -> Unit)? = null
) {
    var drawable by remember(meme?.id, meme?.url, fallbackMood) { mutableStateOf<Drawable?>(null) }

    LaunchedEffect(meme?.id, meme?.url, fallbackMood) {
        drawable = mediaCache.loadDrawable(meme, fallbackMood)
    }

    DisposableEffect(drawable) {
        onDispose {
            (drawable as? AnimatedImageDrawable)?.stop()
        }
    }

    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color(0xFF0A0D12))
            .border(1.dp, accentColor.copy(alpha = 0.42f), shape)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
        contentAlignment = Alignment.Center
    ) {
        val current = drawable
        if (current != null) {
            AndroidView(
                factory = { ctx ->
                    ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        adjustViewBounds = true
                        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                            override fun onViewAttachedToWindow(v: View) {
                                ((v as? ImageView)?.drawable as? AnimatedImageDrawable)?.let { anim ->
                                    anim.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                                    v.post { anim.start() }
                                }
                            }

                            override fun onViewDetachedFromWindow(v: View) {
                                ((v as? ImageView)?.drawable as? AnimatedImageDrawable)?.stop()
                            }
                        })
                    }
                },
                update = { iv ->
                    if (iv.drawable !== current) {
                        (iv.drawable as? AnimatedImageDrawable)?.stop()
                        iv.setImageDrawable(current)
                    }
                    if (current is AnimatedImageDrawable) {
                        current.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                        iv.post {
                            if (iv.isAttachedToWindow) {
                                current.start()
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            DoomMascotHero(mood = fallbackMood, size = 128.dp)
        }
    }
}
