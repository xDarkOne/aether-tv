package dev.xdark.aethertv.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class TvOsSymbol {
    ControlCenter,
    Hdmi,
    Wallpaper,
    Screensaver,
    Settings,
    Eye,
    Wifi,
    Pin,
    MoveLeft,
    MoveRight,
    Info,
    Power,
    Audio,
    SleepTimer,
    Search,
    Home,
    Folder,
    Play,
    Pause,
    SkipNext,
    Edit,
    Trash,
    Sliders,
    Cloud,
    Refresh,
    Plus,
    AppsGrid,
    Move,
    Star,
}

@Composable
fun TvOsIcon(
    symbol: TvOsSymbol,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.088f, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (symbol) {
            TvOsSymbol.ControlCenter -> {
                // Two Apple-style toggle pills stacked vertically
                val pillH = h * 0.32f
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.10f, h * 0.14f),
                    size = Size(w * 0.80f, pillH),
                    cornerRadius = CornerRadius(pillH / 2f, pillH / 2f),
                    style = stroke,
                )
                drawCircle(
                    color = tint,
                    radius = pillH * 0.28f,
                    center = Offset(w * 0.72f, h * 0.14f + pillH / 2f),
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.10f, h * 0.56f),
                    size = Size(w * 0.80f, pillH),
                    cornerRadius = CornerRadius(pillH / 2f, pillH / 2f),
                    style = stroke,
                )
                drawCircle(
                    color = tint,
                    radius = pillH * 0.28f,
                    center = Offset(w * 0.28f, h * 0.56f + pillH / 2f),
                )
            }

            TvOsSymbol.Hdmi -> {
                val p = Path().apply {
                    moveTo(w * 0.16f, h * 0.28f)
                    lineTo(w * 0.84f, h * 0.28f)
                    lineTo(w * 0.84f, h * 0.58f)
                    lineTo(w * 0.72f, h * 0.72f)
                    lineTo(w * 0.28f, h * 0.72f)
                    lineTo(w * 0.16f, h * 0.58f)
                    close()
                }
                drawPath(p, color = tint, style = stroke)
                drawLine(
                    color = tint,
                    start = Offset(w * 0.34f, h * 0.50f),
                    end = Offset(w * 0.66f, h * 0.50f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }

            TvOsSymbol.Wallpaper -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.12f, h * 0.18f),
                    size = Size(w * 0.76f, h * 0.64f),
                    cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
                    style = stroke,
                )
                drawCircle(
                    color = tint,
                    radius = w * 0.08f,
                    center = Offset(w * 0.34f, h * 0.38f),
                )
                val mountain = Path().apply {
                    moveTo(w * 0.20f, h * 0.74f)
                    lineTo(w * 0.44f, h * 0.52f)
                    lineTo(w * 0.58f, h * 0.64f)
                    lineTo(w * 0.70f, h * 0.48f)
                    lineTo(w * 0.82f, h * 0.74f)
                }
                drawPath(mountain, color = tint, style = stroke)
            }

            TvOsSymbol.Screensaver -> {
                drawCircle(
                    color = tint,
                    radius = w * 0.36f,
                    center = Offset(w * 0.5f, h * 0.5f),
                    style = stroke,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.5f, h * 0.5f),
                    end = Offset(w * 0.5f, h * 0.28f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.5f, h * 0.5f),
                    end = Offset(w * 0.68f, h * 0.56f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }

            TvOsSymbol.Settings -> {
                drawCircle(
                    color = tint,
                    radius = w * 0.17f,
                    center = Offset(w * 0.5f, h * 0.5f),
                    style = stroke,
                )
                for (i in 0 until 8) {
                    val angle = Math.toRadians(i * 45.0)
                    val innerR = w * 0.27f
                    val outerR = w * 0.39f
                    drawLine(
                        color = tint,
                        start = Offset(
                            w * 0.5f + (kotlin.math.cos(angle) * innerR).toFloat(),
                            h * 0.5f + (kotlin.math.sin(angle) * innerR).toFloat(),
                        ),
                        end = Offset(
                            w * 0.5f + (kotlin.math.cos(angle) * outerR).toFloat(),
                            h * 0.5f + (kotlin.math.sin(angle) * outerR).toFloat(),
                        ),
                        strokeWidth = stroke.width * 1.15f,
                        cap = StrokeCap.Round,
                    )
                }
            }

            TvOsSymbol.Eye -> {
                val eye = Path().apply {
                    moveTo(w * 0.10f, h * 0.50f)
                    quadraticTo(w * 0.50f, h * 0.14f, w * 0.90f, h * 0.50f)
                    quadraticTo(w * 0.50f, h * 0.86f, w * 0.10f, h * 0.50f)
                    close()
                }
                drawPath(eye, color = tint, style = stroke)
                drawCircle(
                    color = tint,
                    radius = w * 0.13f,
                    center = Offset(w * 0.5f, h * 0.5f),
                )
            }

            TvOsSymbol.Wifi -> {
                drawArc(
                    color = tint,
                    startAngle = 225f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(w * 0.12f, h * 0.24f),
                    size = Size(w * 0.76f, h * 0.76f),
                    style = stroke,
                )
                drawArc(
                    color = tint,
                    startAngle = 225f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(w * 0.27f, h * 0.40f),
                    size = Size(w * 0.46f, h * 0.46f),
                    style = stroke,
                )
                drawCircle(
                    color = tint,
                    radius = w * 0.065f,
                    center = Offset(w * 0.5f, h * 0.74f),
                )
            }

            TvOsSymbol.Pin -> {
                drawCircle(
                    color = tint,
                    radius = w * 0.22f,
                    center = Offset(w * 0.5f, h * 0.34f),
                    style = stroke,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.5f, h * 0.56f),
                    end = Offset(w * 0.5f, h * 0.86f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }

            TvOsSymbol.MoveLeft -> {
                val p = Path().apply {
                    moveTo(w * 0.62f, h * 0.22f)
                    lineTo(w * 0.34f, h * 0.50f)
                    lineTo(w * 0.62f, h * 0.78f)
                }
                drawPath(p, color = tint, style = stroke)
            }

            TvOsSymbol.MoveRight -> {
                val p = Path().apply {
                    moveTo(w * 0.38f, h * 0.22f)
                    lineTo(w * 0.66f, h * 0.50f)
                    lineTo(w * 0.38f, h * 0.78f)
                }
                drawPath(p, color = tint, style = stroke)
            }

            TvOsSymbol.Info -> {
                drawCircle(
                    color = tint,
                    radius = w * 0.38f,
                    center = Offset(w * 0.5f, h * 0.5f),
                    style = stroke,
                )
                drawCircle(
                    color = tint,
                    radius = w * 0.055f,
                    center = Offset(w * 0.5f, h * 0.34f),
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.5f, h * 0.48f),
                    end = Offset(w * 0.5f, h * 0.70f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }

            TvOsSymbol.Power -> {
                drawArc(
                    color = tint,
                    startAngle = -55f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = Offset(w * 0.16f, h * 0.18f),
                    size = Size(w * 0.68f, h * 0.68f),
                    style = stroke,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.50f, h * 0.12f),
                    end = Offset(w * 0.50f, h * 0.48f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }

            TvOsSymbol.Audio -> {
                // Apple AirPlay-style concentric audio waves + speaker triangle
                drawArc(
                    color = tint,
                    startAngle = 150f,
                    sweepAngle = 240f,
                    useCenter = false,
                    topLeft = Offset(w * 0.14f, h * 0.14f),
                    size = Size(w * 0.72f, h * 0.72f),
                    style = stroke,
                )
                drawArc(
                    color = tint,
                    startAngle = 160f,
                    sweepAngle = 220f,
                    useCenter = false,
                    topLeft = Offset(w * 0.28f, h * 0.28f),
                    size = Size(w * 0.44f, h * 0.44f),
                    style = stroke,
                )
                val tri = Path().apply {
                    moveTo(w * 0.50f, h * 0.58f)
                    lineTo(w * 0.66f, h * 0.84f)
                    lineTo(w * 0.34f, h * 0.84f)
                    close()
                }
                drawPath(tri, color = tint)
            }

            TvOsSymbol.SleepTimer -> {
                drawCircle(
                    color = tint,
                    radius = w * 0.36f,
                    center = Offset(w * 0.5f, h * 0.52f),
                    style = stroke,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.40f, h * 0.10f),
                    end = Offset(w * 0.60f, h * 0.10f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.5f, h * 0.52f),
                    end = Offset(w * 0.64f, h * 0.38f),
                    strokeWidth = stroke.width,
                    cap = StrokeCap.Round,
                )
            }

            TvOsSymbol.Search -> {
                drawCircle(
                    color = tint,
                    radius = w * 0.28f,
                    center = Offset(w * 0.44f, h * 0.44f),
                    style = stroke,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.64f, h * 0.64f),
                    end = Offset(w * 0.84f, h * 0.84f),
                    strokeWidth = stroke.width * 1.15f,
                    cap = StrokeCap.Round,
                )
            }

            TvOsSymbol.Home -> {
                val roof = Path().apply {
                    moveTo(w * 0.14f, h * 0.48f)
                    lineTo(w * 0.50f, h * 0.16f)
                    lineTo(w * 0.86f, h * 0.48f)
                }
                drawPath(roof, color = tint, style = stroke)
                val body = Path().apply {
                    moveTo(w * 0.24f, h * 0.42f)
                    lineTo(w * 0.24f, h * 0.82f)
                    lineTo(w * 0.76f, h * 0.82f)
                    lineTo(w * 0.76f, h * 0.42f)
                }
                drawPath(body, color = tint, style = stroke)
            }

            TvOsSymbol.Folder -> {
                val p = Path().apply {
                    moveTo(w * 0.12f, h * 0.28f)
                    lineTo(w * 0.40f, h * 0.28f)
                    lineTo(w * 0.48f, h * 0.36f)
                    lineTo(w * 0.88f, h * 0.36f)
                    lineTo(w * 0.88f, h * 0.78f)
                    lineTo(w * 0.12f, h * 0.78f)
                    close()
                }
                drawPath(p, color = tint, style = stroke)
            }

            TvOsSymbol.Play -> {
                val p = Path().apply {
                    moveTo(w * 0.28f, h * 0.20f)
                    lineTo(w * 0.80f, h * 0.50f)
                    lineTo(w * 0.28f, h * 0.80f)
                    close()
                }
                drawPath(p, color = tint)
            }

            TvOsSymbol.Pause -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.24f, h * 0.22f),
                    size = Size(w * 0.18f, h * 0.56f),
                    cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.58f, h * 0.22f),
                    size = Size(w * 0.18f, h * 0.56f),
                    cornerRadius = CornerRadius(w * 0.06f, w * 0.06f),
                )
            }

            TvOsSymbol.SkipNext -> {
                val p = Path().apply {
                    moveTo(w * 0.18f, h * 0.24f)
                    lineTo(w * 0.62f, h * 0.50f)
                    lineTo(w * 0.18f, h * 0.76f)
                    close()
                }
                drawPath(p, color = tint)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.70f, h * 0.24f),
                    size = Size(w * 0.12f, h * 0.52f),
                    cornerRadius = CornerRadius(w * 0.04f, w * 0.04f),
                )
            }

            TvOsSymbol.Edit -> {
                val p = Path().apply {
                    moveTo(w * 0.20f, h * 0.80f)
                    lineTo(w * 0.26f, h * 0.60f)
                    lineTo(w * 0.68f, h * 0.18f)
                    lineTo(w * 0.82f, h * 0.32f)
                    lineTo(w * 0.40f, h * 0.74f)
                    close()
                }
                drawPath(p, color = tint, style = stroke)
            }

            TvOsSymbol.Trash -> {
                drawLine(tint, Offset(w * 0.18f, h * 0.28f), Offset(w * 0.82f, h * 0.28f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.38f, h * 0.18f), Offset(w * 0.62f, h * 0.18f), stroke.width, StrokeCap.Round)
                val bin = Path().apply {
                    moveTo(w * 0.26f, h * 0.28f)
                    lineTo(w * 0.30f, h * 0.82f)
                    lineTo(w * 0.70f, h * 0.82f)
                    lineTo(w * 0.74f, h * 0.28f)
                }
                drawPath(bin, color = tint, style = stroke)
            }

            TvOsSymbol.Sliders -> {
                val ys = listOf(h * 0.26f, h * 0.50f, h * 0.74f)
                val xs = listOf(w * 0.34f, w * 0.66f, w * 0.44f)
                ys.forEachIndexed { idx, y ->
                    drawLine(tint, Offset(w * 0.14f, y), Offset(w * 0.86f, y), stroke.width, StrokeCap.Round)
                    drawCircle(tint, radius = w * 0.085f, center = Offset(xs[idx], y))
                }
            }

            TvOsSymbol.Cloud -> {
                drawCircle(tint, radius = w * 0.20f, center = Offset(w * 0.46f, h * 0.46f), style = stroke)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.16f, h * 0.48f),
                    size = Size(w * 0.68f, h * 0.28f),
                    cornerRadius = CornerRadius(h * 0.14f, h * 0.14f),
                    style = stroke,
                )
            }

            TvOsSymbol.Refresh -> {
                drawArc(
                    color = tint,
                    startAngle = 35f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.18f),
                    size = Size(w * 0.64f, h * 0.64f),
                    style = stroke,
                )
                val tip = Path().apply {
                    moveTo(w * 0.74f, h * 0.18f)
                    lineTo(w * 0.84f, h * 0.36f)
                    lineTo(w * 0.64f, h * 0.36f)
                }
                drawPath(tip, color = tint, style = stroke)
            }

            TvOsSymbol.Plus -> {
                drawLine(
                    color = tint,
                    start = Offset(w * 0.50f, h * 0.20f),
                    end = Offset(w * 0.50f, h * 0.80f),
                    strokeWidth = stroke.width * 1.15f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = tint,
                    start = Offset(w * 0.20f, h * 0.50f),
                    end = Offset(w * 0.80f, h * 0.50f),
                    strokeWidth = stroke.width * 1.15f,
                    cap = StrokeCap.Round,
                )
            }

            TvOsSymbol.AppsGrid -> {
                val r = CornerRadius(w * 0.08f, w * 0.08f)
                val sz = Size(w * 0.30f, h * 0.30f)
                drawRoundRect(tint, topLeft = Offset(w * 0.15f, h * 0.15f), size = sz, cornerRadius = r, style = stroke)
                drawRoundRect(tint, topLeft = Offset(w * 0.55f, h * 0.15f), size = sz, cornerRadius = r, style = stroke)
                drawRoundRect(tint, topLeft = Offset(w * 0.15f, h * 0.55f), size = sz, cornerRadius = r, style = stroke)
                drawRoundRect(tint, topLeft = Offset(w * 0.55f, h * 0.55f), size = sz, cornerRadius = r, style = stroke)
            }

            TvOsSymbol.Move -> {
                // Horizontal & vertical cross with arrowheads
                drawLine(tint, Offset(w * 0.18f, h * 0.50f), Offset(w * 0.82f, h * 0.50f), stroke.width, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.18f), Offset(w * 0.50f, h * 0.82f), stroke.width, StrokeCap.Round)
                val leftArr = Path().apply {
                    moveTo(w * 0.28f, h * 0.38f); lineTo(w * 0.14f, h * 0.50f); lineTo(w * 0.28f, h * 0.62f)
                }
                val rightArr = Path().apply {
                    moveTo(w * 0.72f, h * 0.38f); lineTo(w * 0.86f, h * 0.50f); lineTo(w * 0.72f, h * 0.62f)
                }
                val upArr = Path().apply {
                    moveTo(w * 0.38f, h * 0.28f); lineTo(w * 0.50f, h * 0.14f); lineTo(w * 0.62f, h * 0.28f)
                }
                val downArr = Path().apply {
                    moveTo(w * 0.38f, h * 0.72f); lineTo(w * 0.50f, h * 0.86f); lineTo(w * 0.62f, h * 0.72f)
                }
                drawPath(leftArr, tint, style = stroke)
                drawPath(rightArr, tint, style = stroke)
                drawPath(upArr, tint, style = stroke)
                drawPath(downArr, tint, style = stroke)
            }

            TvOsSymbol.Star -> {
                val star = Path().apply {
                    val cx = w * 0.5f
                    val cy = h * 0.5f
                    val outer = w * 0.38f
                    val inner = w * 0.17f
                    for (i in 0 until 10) {
                        val rad = if (i % 2 == 0) outer else inner
                        val angle = Math.toRadians(-90.0 + i * 36.0)
                        val x = cx + (kotlin.math.cos(angle) * rad).toFloat()
                        val y = cy + (kotlin.math.sin(angle) * rad).toFloat()
                        if (i == 0) moveTo(x, y) else lineTo(x, y)
                    }
                    close()
                }
                drawPath(star, tint, style = stroke)
            }
        }
    }
}
