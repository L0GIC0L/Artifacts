package io.github.l0gic0l.artifacts.ui.components

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.l0gic0l.artifacts.install.AppRow
import io.github.l0gic0l.artifacts.ui.expressive.rememberMorphingShape
import io.github.l0gic0l.artifacts.ui.theme.tint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val BadgeSize = 48.dp

/**
 * [app]'s own icon where the phone has it. An app that is not installed gets its first letter instead, and one for the
 * watch a watch, each in a color that stays with its name. The badge changes shape while [active].
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AppBadge(app: AppRow, active: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val pixels = with(LocalDensity.current) { BadgeSize.roundToPx() }
    val icon by produceState<ImageBitmap?>(null, app.packageName, app.installed, app.watch, pixels) {
        value = if (app.watch || app.installed == null) null else withContext(Dispatchers.IO) { iconOf(context, app.packageName, pixels) }
    }
    val colors = tint(app.label.hashCode().mod(12) * 30f)
    Box(
        modifier.size(BadgeSize).clip(rememberMorphingShape(if (active) MaterialShapes.SoftBurst else MaterialShapes.Cookie9Sided)).background(colors.container),
        contentAlignment = Alignment.Center,
    ) {
        val shown = icon
        when {
            shown != null -> Image(shown, contentDescription = null, modifier = Modifier.fillMaxSize())
            app.watch -> Icon(Icons.Rounded.Watch, contentDescription = null, tint = colors.onContainer, modifier = Modifier.size(BadgeSize * 0.52f))
            else -> Text(
                app.label.take(1).uppercase(), color = colors.onContainer, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}

/** The launcher icon of [packageName] as a square of [size] pixels, or null if it is not installed. */
private fun iconOf(context: Context, packageName: String, size: Int): ImageBitmap? {
    val icon = try {
        context.packageManager.getApplicationIcon(packageName)
    } catch (_: PackageManager.NameNotFoundException) {
        return null
    }
    val picture = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(picture)
    if (icon is AdaptiveIconDrawable) {
        // Its layers reach a quarter past each edge. Drawn one by one they fill the badge, where the whole icon would come cut to the phone's own shape.
        for (layer in listOfNotNull(icon.background, icon.foreground)) {
            layer.setBounds(-size / 4, -size / 4, size + size / 4, size + size / 4)
            layer.draw(canvas)
        }
    } else {
        icon.setBounds(size / 6, size / 6, size - size / 6, size - size / 6)
        icon.draw(canvas)
    }
    return picture.asImageBitmap()
}
