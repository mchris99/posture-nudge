package io.github.mchris99.posturenudge.ui

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.widget.ImageView
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Plays assets/anim/<exerciseId>.gif in a loop. Shows nothing if the exercise has no animation.
 * Uses the platform GIF decoder (Android 9+, our minimum), so no image library is needed.
 * If the phone's "Remove animations" setting is on, it shows the first frame only.
 */
@Composable
fun ExerciseAnimation(exerciseId: String, exerciseName: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val drawable: Drawable = remember(exerciseId) {
        runCatching {
            ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.assets, "anim/$exerciseId.gif"))
        }.getOrNull()
    } ?: return
    val animate = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }

    DisposableEffect(drawable) {
        val anim = drawable as? AnimatedImageDrawable
        if (animate) anim?.start()
        onDispose { anim?.stop() }
    }

    AndroidView(
        factory = { ctx ->
            ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = "Animation of $exerciseName"
            }
        },
        update = { it.setImageDrawable(drawable) },
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 260.dp)
            .aspectRatio(400f / 320f)
            .clip(RoundedCornerShape(16.dp)),
    )
}
