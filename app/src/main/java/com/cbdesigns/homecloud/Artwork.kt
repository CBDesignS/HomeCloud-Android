package com.cbdesigns.homecloud

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

enum class Mark(val svg: String) {
    Home("M3 11L12 3L21 11V20H15V14H9V20H3Z"),
    Folder("M3 6Q3 4 5 4H10L12 7H19Q21 7 21 9V18Q21 20 19 20H5Q3 20 3 18ZM3 10H21"),
    Activity("M2 12H7L10 4L14 20L17 12H22"),
    Settings("M4 6H8M12 6H20M4 12H14M18 12H20M4 18H6M10 18H20M8 6a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M14 12a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M6 18a2 2 0 1 0 4 0a2 2 0 1 0 -4 0"),
    Photo("M3 5Q3 3 5 3H19Q21 3 21 5V19Q21 21 19 21H5Q3 21 3 19ZM3 17L9 11L14 16L17 13L21 17M15 8H16"),
    Phone("M8 2H16Q18 2 18 4V20Q18 22 16 22H8Q6 22 6 20V4Q6 2 8 2M11 18H13"),
    Check("M5 12L10 17L19 7"),
    Back("M20 12H4M11 5L4 12L11 19"),
    Right("M10 6L16 12L10 18"),
    Upload("M12 16V3M6 9L12 3L18 9M4 16V20H20V16"),
    Cloud("M6 19C0 19 0 10 5 10C6 2 17 2 18 10C24 10 24 19 18 19ZM8 14L12 10L16 14M12 11V18")
}

@Composable
fun Glyph(mark: Mark, tint: Color = LocalContentColor.current, width: Int = 24) {
    val shape = remember(mark) { PathParser().parsePathString(mark.svg).toPath() }
    Canvas(Modifier.size(width.dp)) {
        scale(size.width / 24f, pivot = Offset.Zero) {
            drawPath(shape, tint, style = Stroke(1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun Landscape(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        drawCircle(Color(0x302FE3B7), w * .31f, Offset(w * .91f, h * .37f))
        val sun = Offset(w * .86f, h * .27f)
        drawCircle(Color(0x22FFE5B6), 22.dp.toPx(), sun)
        drawCircle(Color(0xFFFFD599), 13.dp.toPx(), sun)
        fun hill(color: Long, x: Float, y: Float, end: Float) {
            val path = Path().apply {
                moveTo(0f, h)
                cubicTo(w * .46f, h, w * x, h * y, w, h * end)
                lineTo(w,h)
                close()
            }
            drawPath(path, Color(color))
        }
        hill(0xFF289987, .83f, .45f, .39f)
        hill(0xFF157E75, .72f, .53f, .76f)
        // A small, lit home on the far ridge, clear of the server details.
        val unit = minOf(w / 320f, h / 155f)
        translate(w * .855f, h * .65f) {
            scale(unit, pivot = Offset.Zero) {
                drawRect(Color(0xFFDAF4DF), Offset(-11f, -10f), Size(22f, 16f))
                drawPath(Path().apply {
                    moveTo(-15f, -9f)
                    lineTo(0f, -22f)
                    lineTo(15f, -9f)
                    close()
                }, Color(0xFF073D47))
                drawRect(Color(0xFF175256), Offset(-3f, -4f), Size(6f, 10f))
                drawCircle(Color(0xFFFFBB62), 2.4f, Offset(0f, -13f))
            }
        }
        hill(0xFF095E59, .89f, .83f, .58f)
    }
}
