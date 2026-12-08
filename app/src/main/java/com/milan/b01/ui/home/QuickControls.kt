package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Grid
import androidx.compose.foundation.layout.GridConfigurationScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.VehicleStatus
import com.milan.b01.data.VerificationPhase
import com.milan.b01.data.VerificationState
import com.milan.b01.protocol.CommandKey
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.ui.components.QuickAction
import com.milan.b01.ui.control.ControlWaitCopy
import com.milan.b01.ui.control.ControlWaitTier
import com.milan.b01.ui.icons.MilanIconKind

/**
 * 快捷动作单格的最小可读宽度。
 *
 * 取图标本身的 64dp 作为下限：这样 320dp 窄屏的手机容器也有约 74dp/格，四项排得下；
 * 只有极窄容器（< 280dp）才退回 2×2，不拿"四宫格"去顶替手机上的单行。
 */
private val QuickCellMinWidth = 64.dp

/** 快捷动作的列间距与行间距。 */
private val QuickCellGap = 8.dp

/**
 * 列数由 Grid 在测量阶段读到的容器宽度算出来，而不是在 Composable 里判断屏幕宽度：
 * 四格放得下就 1×4，放不下才 2×2。只有 4 和 2 两种，不排 3 列——四个动作排成 3+1 会留下一个孤格。
 * 64dp 的判据意味着容器宽度 280dp 以上都是四列，也就是所有直板手机都是单行四项。
 */
private fun GridConfigurationScope.quickColumns() {
    gap(QuickCellGap)
    val minCell = QuickCellMinWidth.roundToPx()
    val gap = QuickCellGap.roundToPx()
    val columns = quickColumnCount(constraints.maxWidth, minCell, gap)
    repeat(columns) { column(1.fr) }
}

/** 一排四个高频动作：锁、空调、后备箱、寻车。手机上就是单行四项，极窄容器才退回 2×2。 */
@Composable
internal fun QuickControls(
    status: VehicleStatus,
    gate: ControlGate,
    /** 待裁决的指令：它的结果还不知道，四个按钮都要禁用（再点一次可能下发两遍）。 */
    uncertain: String? = null,
    /** 已发出、待车辆确认的指令：同样禁用，并把对应那一格的文案改成共享短词"未确认"。 */
    verification: VerificationState? = null,
    /** 还有几条待确认指令没有展示在主卡上：保持禁用，避免“只看到一条结案就重发”。 */
    verificationExtraCount: Int = 0,
    onControl: (ControlCommand) -> Unit,
) {
    val locked = status.locked
    val lockCommand = when (locked) {
        true -> ControlCommands[CommandKey.Static.UNLOCK]
        false -> ControlCommands[CommandKey.Static.LOCK]
        null -> null
    }
    val acIsOn = acOn(status)
    val acCommand = when (acIsOn) {
        true -> ControlCommands[CommandKey.Static.AC_OFF]
        false -> ControlCommands[CommandKey.Static.AC_ON]
        null -> null
    }
    val trunkOpen = StatusMapper.trunkOpen(status.signals)
    val trunkCommand = trunkOpen?.let { open ->
        ControlCommands[if (open) CommandKey.Static.TRUNK_CLOSE else CommandKey.Static.TRUNK_OPEN]
    }
    val findCarCommand: ControlCommand = ControlCommands[CommandKey.Static.HONK]
    val awaiting = verification?.takeIf { it.phase == VerificationPhase.WAITING }
    // 只有一个开关：四个动作共用一个"现在能不能点"的判定，避免出现"锁灰了但充电还能点"。
    val actionsEnabled = gate.isOpen && uncertain == null && awaiting == null &&
        verificationExtraCount == 0

    // 只把"未确认"写回真正对应的那一格；其它格保持原来的状态说明。
    // 用词走共享词表，与小组件/磁贴同一口径。身份比对走 CommandKey，避免文案改字后对不上。
    fun hintFor(command: ControlCommand?, fallback: String): String = if (awaiting != null && command != null && CommandKey.parse(awaiting.label) == command.key) {
        ControlWaitCopy.short(ControlWaitTier.UNCONFIRMED)
    } else {
        fallback
    }

    Grid(
        config = { quickColumns() },
        modifier = Modifier.fillMaxWidth(),
    ) {
        QuickAction(
            // 0.4.15 起图标画车况（与小组件同一条规则）：已上锁是闭合锁，解锁是开口锁；
            // 首页不点亮颜色，状态仍由下方 hint 说清楚。
            kind = if (locked == false) MilanIconKind.Unlock else MilanIconKind.Lock,
            label = when (locked) {
                true -> "解锁"
                false -> "上锁"
                null -> "门锁"
            },
            hint = hintFor(
                lockCommand,
                when (status.locked) {
                    true -> "已上锁"
                    false -> "未上锁"
                    null -> "锁止未知"
                },
            ),
            busy = gate.busyWith(lockCommand),
            enabled = lockCommand != null && actionsEnabled,
            modifier = Modifier.fillMaxWidth(),
            onClick = { lockCommand?.let(onControl) },
        )
        QuickAction(
            kind = MilanIconKind.Snowflake,
            label = "空调",
            hint = hintFor(
                acCommand,
                when (acIsOn) {
                    true -> "已开启"
                    false -> "已关闭"
                    null -> "状态未同步"
                },
            ),
            busy = gate.busyWith(acCommand),
            enabled = acCommand != null && actionsEnabled,
            modifier = Modifier.fillMaxWidth(),
            onClick = { acCommand?.let(onControl) },
        )
        QuickAction(
            kind = if (trunkOpen == true) MilanIconKind.Trunk else MilanIconKind.TrunkClosed,
            label = "后备箱",
            hint = hintFor(
                trunkCommand,
                when (trunkOpen) {
                    true -> "已打开"
                    false -> "已关闭"
                    null -> "状态未同步"
                },
            ),
            busy = gate.busyWith(trunkCommand),
            enabled = trunkCommand != null && actionsEnabled,
            modifier = Modifier.fillMaxWidth(),
            onClick = { trunkCommand?.let(onControl) },
        )
        QuickAction(
            kind = MilanIconKind.Horn,
            label = "寻车",
            hint = hintFor(findCarCommand, "鸣笛"),
            busy = gate.busyWith(findCarCommand),
            enabled = actionsEnabled,
            modifier = Modifier.fillMaxWidth(),
            onClick = { onControl(findCarCommand) },
        )
    }
}
