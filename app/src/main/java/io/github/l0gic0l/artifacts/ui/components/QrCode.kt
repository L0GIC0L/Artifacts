package io.github.l0gic0l.artifacts.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder
import io.github.l0gic0l.artifacts.ui.theme.corner

/** Whether each square of the QR code for [text] is black, by row and column. */
internal fun qrSquares(text: String): List<BooleanArray> = Encoder.encode(text, ErrorCorrectionLevel.M).matrix.let { m -> List(m.height) { y -> BooleanArray(m.width) { x -> m.get(x, y).toInt() == 1 } } }

/** A QR code of [text]. It is black on white in every theme, since many cameras cannot read it any other way. */
@Composable
internal fun QrCode(text: String, description: String, modifier: Modifier = Modifier) {
    val rows = remember(text) { qrSquares(text) }
    Canvas(modifier.background(Color.White, corner(24.dp)).padding(24.dp).semantics { contentDescription = description }) {
        // Whole pixels, so that no thin white lines appear between the squares.
        val square = (size.minDimension / rows.size).toInt().coerceAtLeast(1).toFloat()
        val left = ((size.width - square * rows.size) / 2).toInt().toFloat()
        val top = ((size.height - square * rows.size) / 2).toInt().toFloat()
        rows.forEachIndexed { y, row -> row.forEachIndexed { x, black -> if (black) drawRect(Color.Black, Offset(left + x * square, top + y * square), Size(square, square)) } }
    }
}
