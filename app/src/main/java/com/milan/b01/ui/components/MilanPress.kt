package com.milan.b01.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.milan.b01.ui.theme.MilanMotion

/**
 * 控车键的按压反馈：按下时整颗键缩到 [MilanMotion.PRESS_SCALE]，松开回到原尺寸。
 *
 * 0.4.59 之前快捷动作、圆形键、控制瓦片点下去只有一次"点击"事件，没有任何视觉或触觉回应：
 * 用户按下到车辆回报之间，屏幕上什么都不变，只能靠 spinner 猜"我到底点中了吗"。
 * 按压缩放解决的是**按下那一刻**的确认，spinner 解决的是"正在执行"，两者不能互相替代。
 *
 * 只缩不放大的理由：按压是"我压下去了"，不是"这个按钮更重要"，放大就成了强调。
 * 时长取 [MilanMotion.PRESS_MS]（90ms）：再长就会在快速连按时显得粘手。
 */
fun Modifier.milanPressScale(
    interactionSource: MutableInteractionSource,
    enabled: Boolean = true,
): Modifier = composed {
    if (!enabled) return@composed this
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) MilanMotion.PRESS_SCALE else 1f,
        animationSpec = tween(MilanMotion.PRESS_MS),
        label = "press",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * 记住一个按压交互源：给 [milanPressScale] 与 `clickable` 共用同一个实例，
 * 两处读到的才是同一次按压。
 */
@Composable
fun rememberPressSource(): MutableInteractionSource = remember { MutableInteractionSource() }

/**
 * 下发控车指令时的触觉确认。
 *
 * 控车是不可逆的物理动作（解锁、开后备箱、鸣笛），点错了要等车端回报才知道。
 * 一次轻触觉让手指先确认"指令已受理"，比等 spinner 转起来更早。
 *
 * 用 [HapticFeedbackType.LongPress] 而不是 `TextHandleMove`：后者是极轻的刻度感，
 * 在控车这种重量级动作上几乎察觉不到。
 */
@Composable
fun rememberControlHaptic(): () -> Unit {
    val haptic = LocalHapticFeedback.current
    return remember(haptic) {
        { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
    }
}
