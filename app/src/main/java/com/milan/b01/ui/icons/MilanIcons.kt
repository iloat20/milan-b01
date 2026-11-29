package com.milan.b01.ui.icons

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.milan.b01.R
import kotlin.math.cos
import kotlin.math.sin
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanBackground

/**
 * 车控图标集。
 *
 * 一级动作（锁/空调/充电/哨兵）在首页和小组件统一使用 [actionSurfaceImageRes]
 * 的特斯拉式单色实心 glyph；折叠行、卡片标题、卡内状态格与控制按钮用 [MilanCardIcon]
 * 的同一套实心图形。只有 12dp HeroBadge、chevron 等辅助标记保留线稿。
 */
enum class MilanIconKind {
    Car,
    Lock,
    Unlock,
    Trunk,
    TrunkClosed,
    Window,
    Horn,
    Snowflake,
    Bolt,
    Chart,
    Person,
    Refresh,
    Thermo,
    Tire,
    Location,
    Chevron,
    ChevronLeft,
    Close,
    Check,
    Power,
    Battery,
    Clock,
    Shield,
}

/** 小尺寸状态行/车身卡可用的共享 VectorDrawable；没有的继续走 Canvas。 */
private fun actionIconRes(kind: MilanIconKind): Int? = when (kind) {
    MilanIconKind.Lock -> R.drawable.ic_action_lock
    MilanIconKind.Unlock -> R.drawable.ic_action_unlock
    // 后备箱没有 18dp 矢量版：状态行/车身卡走 Canvas，首页/小组件不在快捷行展示。
    MilanIconKind.Trunk -> null
    MilanIconKind.TrunkClosed -> null
    MilanIconKind.Window -> R.drawable.ic_action_window
    MilanIconKind.Horn -> R.drawable.ic_tesla_horn
    MilanIconKind.Snowflake -> R.drawable.ic_action_climate
    MilanIconKind.Bolt -> R.drawable.ic_action_bolt
    else -> null
}

/**
 * 一级动作的实心 glyph；首页快捷动作与 4×2 小组件**共用这一份**，是唯一出口。
 * 小组件（Glance）不许直接写 `R.drawable.ic_tesla_*`，否则两边各改一半就会"图标和首页不一样"。
 */
internal fun actionSurfaceImageRes(kind: MilanIconKind): Int? = when (kind) {
    MilanIconKind.Lock -> R.drawable.ic_tesla_lock
    MilanIconKind.Unlock -> R.drawable.ic_tesla_unlock
    // 后备箱回到 0.3.99 那一版线稿（`ic_action_trunk`，开/合共用）：0.4.8–0.4.10 的双态
    // 车侧车模 24dp 下像“一辆车”；车身卡仍用 ic_tesla_trunk 行李箱 glyph。
    MilanIconKind.Trunk -> R.drawable.ic_action_trunk
    MilanIconKind.TrunkClosed -> R.drawable.ic_action_trunk
    MilanIconKind.Window -> R.drawable.ic_tesla_window
    MilanIconKind.Snowflake -> R.drawable.ic_tesla_climate
    MilanIconKind.Bolt -> R.drawable.ic_tesla_bolt
    MilanIconKind.Shield -> R.drawable.ic_tesla_sentry
    MilanIconKind.Horn -> R.drawable.ic_tesla_horn
    else -> null
}

/**
 * 一级动作的特斯拉式单色图标：锁/风扇/闪电/哨兵眼按参考截图轮廓直接矢量化，
 * 24 viewport、实心填充；尺寸由调用方决定。
 */
@Composable
fun MilanActionIcon(
    kind: MilanIconKind,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = MilanText,
    contentDescription: String? = null,
) {
    val res = actionSurfaceImageRes(kind)
    if (res != null) {
        Image(
            painter = painterResource(res),
            contentDescription = contentDescription,
            modifier = modifier.size(size),
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(tint),
        )
    } else {
        MilanIcon(
            kind = kind,
            modifier = modifier,
            size = size,
            tint = tint,
            contentDescription = contentDescription,
        )
    }
}

/**
 * 图标。[contentDescription] 为 null 表示装饰性图标（外层按钮已经带语义）；
 * 单独承载含义时请传文案，否则 TalkBack 只会读出"按钮"。
 */
@Composable
fun MilanIcon(
    kind: MilanIconKind,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    tint: Color = MilanText,
    strokeWidth: Dp = 1.7.dp,
    contentDescription: String? = null,
) {
    val res = actionIconRes(kind)
    if (res != null) {
        Image(
            painter = painterResource(res),
            contentDescription = contentDescription,
            modifier = modifier.size(size),
            colorFilter = ColorFilter.tint(tint),
        )
        return
    }
    Canvas(
        modifier = modifier
            .size(size)
            .semantics {
                if (contentDescription != null) this.contentDescription = contentDescription
            },
    ) {
        drawMilanIcon(kind, tint, strokeWidth.toPx())
    }
}

private fun DrawScope.drawMilanIcon(kind: MilanIconKind, tint: Color, s: Float) {
    val w = size.width
    val h = size.height

    fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float = s) =
        drawLine(tint, Offset(x1 * w, y1 * h), Offset(x2 * w, y2 * h), width, StrokeCap.Round)

    fun box(x: Float, y: Float, bw: Float, bh: Float, r: Float = 0.12f) = drawRoundRect(
        color = tint,
        topLeft = Offset(x * w, y * h),
        size = Size(bw * w, bh * h),
        cornerRadius = CornerRadius(r * w, r * w),
        style = Stroke(s, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    fun circle(cx: Float, cy: Float, r: Float) =
        drawCircle(tint, r * w, Offset(cx * w, cy * h), style = Stroke(s))

    fun arc(start: Float, sweep: Float, x: Float, y: Float, aw: Float, ah: Float) =
        drawArc(
            color = tint,
            startAngle = start,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(x * w, y * h),
            size = Size(aw * w, ah * h),
            style = Stroke(s, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

    fun path(block: Path.() -> Unit) = drawPath(
        path = Path().apply(block),
        color = tint,
        style = Stroke(s, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )

    fun solid(block: Path.() -> Unit) = drawPath(path = Path().apply(block), color = tint)

    when (kind) {
        MilanIconKind.Car -> {
            path {
                moveTo(0.125f * w, 0.654f * h)
                lineTo(0.125f * w, 0.550f * h)
                quadraticTo(0.125f * w, 0.492f * h, 0.183f * w, 0.492f * h)
                lineTo(0.275f * w, 0.492f * h)
                lineTo(0.358f * w, 0.350f * h)
                quadraticTo(0.379f * w, 0.317f * h, 0.421f * w, 0.317f * h)
                lineTo(0.579f * w, 0.317f * h)
                quadraticTo(0.621f * w, 0.317f * h, 0.642f * w, 0.350f * h)
                lineTo(0.725f * w, 0.492f * h)
                lineTo(0.817f * w, 0.492f * h)
                quadraticTo(0.875f * w, 0.492f * h, 0.875f * w, 0.550f * h)
                lineTo(0.875f * w, 0.654f * h)
            }
            line(0.125f, 0.654f, 0.217f, 0.654f)
            arc(180f, 180f, 0.217f, 0.569f, 0.171f, 0.171f)
            line(0.388f, 0.654f, 0.613f, 0.654f)
            arc(180f, 180f, 0.613f, 0.569f, 0.171f, 0.171f)
            line(0.783f, 0.654f, 0.875f, 0.654f)
            circle(0.302f, 0.654f, 0.040f)
            circle(0.698f, 0.654f, 0.040f)
        }

        MilanIconKind.Lock -> {
            box(0.26f, 0.44f, 0.48f, 0.42f, 0.10f)
            arc(180f, 180f, 0.36f, 0.15f, 0.28f, 0.30f)
        }

        MilanIconKind.Unlock -> {
            box(0.26f, 0.44f, 0.48f, 0.42f, 0.10f)
            arc(180f, 120f, 0.40f, 0.15f, 0.28f, 0.30f)
        }

        MilanIconKind.Trunk, MilanIconKind.TrunkClosed -> {
            // 18dp 车身卡用线性车侧；首页和小组件仍是 3D 白瓷车模，二者共用开/合语义。
            val carBody = Path().apply {
                moveTo(0.06f * w, 0.745f * h)
                lineTo(0.06f * w, 0.655f * h)
                lineTo(0.13f * w, 0.625f * h)
                lineTo(0.24f * w, 0.565f * h)
                lineTo(0.32f * w, 0.410f * h)
                lineTo(0.58f * w, 0.390f * h)
                lineTo(0.70f * w, 0.490f * h)
                lineTo(0.92f * w, 0.530f * h)
                lineTo(0.94f * w, 0.600f * h)
                lineTo(0.94f * w, 0.745f * h)
                close()
            }
            drawPath(carBody, tint.copy(alpha = 0.16f))
            drawPath(
                carBody,
                tint,
                style = Stroke(s, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            for (cx in listOf(0.26f, 0.74f)) {
                drawCircle(
                    color = MilanBackground.copy(alpha = 0.90f),
                    radius = 0.072f * w,
                    center = Offset(cx * w, 0.745f * h),
                )
                drawCircle(
                    color = tint,
                    radius = 0.072f * w,
                    center = Offset(cx * w, 0.745f * h),
                    style = Stroke(s),
                )
            }
            if (kind == MilanIconKind.Trunk) {
                // 尾门抬起约 35°：铰链在车尾，门板向左上方掀起，黑色开口露在后备箱位置。
                val hinge = Offset(0.90f * w, 0.552f * h)
                val tip = Offset(0.68f * w, 0.412f * h)
                val cavity = Path().apply {
                    moveTo(hinge.x, hinge.y)
                    lineTo(tip.x, tip.y)
                    lineTo(0.68f * w, 0.545f * h)
                    lineTo(0.90f * w, 0.552f * h)
                    close()
                }
                drawPath(cavity, MilanBackground.copy(alpha = 0.72f))
                drawPath(
                    Path().apply {
                        moveTo(hinge.x, hinge.y)
                        lineTo(tip.x, tip.y)
                    },
                    tint,
                    style = Stroke(s * 1.35f, cap = StrokeCap.Round),
                )
                line(0.68f, 0.545f, 0.90f, 0.552f)
            } else {
                line(0.675f, 0.542f, 0.90f, 0.552f)
            }
        }

        MilanIconKind.Window -> {
            path {
                moveTo(0.20f * w, 0.72f * h)
                lineTo(0.32f * w, 0.34f * h)
                lineTo(0.68f * w, 0.34f * h)
                lineTo(0.80f * w, 0.72f * h)
                close()
            }
            line(0.5f, 0.34f, 0.5f, 0.72f)
        }

        MilanIconKind.Horn -> {
            path {
                moveTo(0.20f * w, 0.44f * h)
                lineTo(0.52f * w, 0.28f * h)
                lineTo(0.52f * w, 0.72f * h)
                lineTo(0.20f * w, 0.56f * h)
                close()
            }
            line(0.20f, 0.44f, 0.20f, 0.56f)
            arc(-52f, 104f, 0.54f, 0.32f, 0.20f, 0.36f)
            arc(-52f, 104f, 0.62f, 0.24f, 0.30f, 0.52f)
        }

        MilanIconKind.Snowflake -> {
            val cx = 0.5f * w
            val cy = 0.5f * h
            val r = 0.29f * w
            for (deg in listOf(0f, 60f, 120f)) {
                val rad = Math.toRadians(deg.toDouble())
                val dx = cos(rad).toFloat()
                val dy = sin(rad).toFloat()
                drawLine(
                    tint,
                    Offset(cx - dx * r, cy - dy * r),
                    Offset(cx + dx * r, cy + dy * r),
                    s,
                    StrokeCap.Round,
                )
                for (sign in listOf(-1f, 1f)) {
                    val ex = cx + sign * dx * r
                    val ey = cy + sign * dy * r
                    val ix = -dx
                    val iy = -dy
                    for (theta in listOf(42f, -42f)) {
                        val t = Math.toRadians(theta.toDouble())
                        val bx = (ix * cos(t) - iy * sin(t)).toFloat()
                        val by = (ix * sin(t) + iy * cos(t)).toFloat()
                        drawLine(
                            tint,
                            Offset(ex, ey),
                            Offset(ex + bx * 0.12f * w, ey + by * 0.12f * h),
                            s * 0.85f,
                            StrokeCap.Round,
                        )
                    }
                }
            }
        }

        MilanIconKind.Bolt -> solid {
            moveTo(0.55f * w, 0.11f * h)
            lineTo(0.27f * w, 0.55f * h)
            lineTo(0.45f * w, 0.55f * h)
            lineTo(0.41f * w, 0.89f * h)
            lineTo(0.73f * w, 0.44f * h)
            lineTo(0.53f * w, 0.44f * h)
            close()
        }

        MilanIconKind.Chart -> {
            box(0.19f, 0.52f, 0.15f, 0.30f, 0.075f)
            box(0.42f, 0.28f, 0.15f, 0.54f, 0.075f)
            box(0.65f, 0.42f, 0.15f, 0.40f, 0.075f)
        }

        MilanIconKind.Person -> {
            circle(0.5f, 0.34f, 0.13f)
            arc(180f, 180f, 0.20f, 0.56f, 0.60f, 0.40f)
        }

        MilanIconKind.Refresh -> {
            // 缺口留在右上，箭头是一个实心三角，17–20dp 下也不会糊成月牙。
            arc(350f, 308f, 0.20f, 0.20f, 0.60f, 0.60f)
            val tipRad = Math.toRadians(298.0)
            val radius = 0.30f * w
            val cx = 0.5f * w
            val cy = 0.5f * h
            val px = cx + (cos(tipRad) * radius).toFloat()
            val py = cy + (sin(tipRad) * radius).toFloat()
            val tangentRad = Math.toRadians(304.0)
            val tx = -sin(tangentRad).toFloat()
            val ty = cos(tangentRad).toFloat()
            val nx = cos(tangentRad).toFloat()
            val ny = sin(tangentRad).toFloat()
            val back = 0.16f * w
            val half = 0.115f * w
            val bx = px - tx * back
            val by = py - ty * back
            drawPath(
                Path().apply {
                    moveTo(px, py)
                    lineTo(bx + nx * half, by + ny * half)
                    lineTo(bx - nx * half, by - ny * half)
                    close()
                },
                tint,
            )
        }

        MilanIconKind.Thermo -> {
            box(0.43f, 0.13f, 0.14f, 0.44f, 0.07f)
            circle(0.5f, 0.72f, 0.13f)
            line(0.41f, 0.30f, 0.34f, 0.30f)
            line(0.41f, 0.44f, 0.34f, 0.44f)
        }

        MilanIconKind.Tire -> {
            circle(0.5f, 0.5f, 0.33f)
            circle(0.5f, 0.5f, 0.12f)
        }

        MilanIconKind.Location -> {
            circle(0.5f, 0.39f, 0.17f)
            line(0.37f, 0.52f, 0.5f, 0.86f)
            line(0.63f, 0.52f, 0.5f, 0.86f)
        }

        MilanIconKind.Chevron -> path {
            moveTo(0.42f * w, 0.28f * h)
            lineTo(0.60f * w, 0.5f * h)
            lineTo(0.42f * w, 0.72f * h)
        }

        MilanIconKind.ChevronLeft -> path {
            moveTo(0.58f * w, 0.28f * h)
            lineTo(0.40f * w, 0.5f * h)
            lineTo(0.58f * w, 0.72f * h)
        }

        MilanIconKind.Close -> {
            line(0.28f, 0.28f, 0.72f, 0.72f)
            line(0.72f, 0.28f, 0.28f, 0.72f)
        }

        MilanIconKind.Check -> {
            line(0.24f, 0.52f, 0.43f, 0.71f)
            line(0.43f, 0.71f, 0.77f, 0.30f)
        }

        MilanIconKind.Power -> {
            arc(140f, 260f, 0.19f, 0.19f, 0.62f, 0.62f)
            line(0.5f, 0.12f, 0.5f, 0.44f)
        }

        MilanIconKind.Battery -> {
            box(0.12f, 0.34f, 0.64f, 0.32f, 0.07f)
            drawRoundRect(
                color = tint,
                topLeft = Offset(0.78f * w, 0.44f * h),
                size = Size(0.08f * w, 0.12f * h),
                cornerRadius = CornerRadius(0.03f * w, 0.03f * w),
            )
        }

        MilanIconKind.Clock -> {
            circle(0.5f, 0.5f, 0.33f)
            line(0.5f, 0.5f, 0.5f, 0.30f)
            line(0.5f, 0.5f, 0.65f, 0.58f)
        }

        MilanIconKind.Shield -> path {
            moveTo(0.5f * w, 0.14f * h)
            lineTo(0.80f * w, 0.26f * h)
            lineTo(0.80f * w, 0.50f * h)
            quadraticTo(0.80f * w, 0.72f * h, 0.5f * w, 0.86f * h)
            quadraticTo(0.20f * w, 0.72f * h, 0.20f * w, 0.50f * h)
            lineTo(0.20f * w, 0.26f * h)
            close()
        }
    }
}
