package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.VehicleStatus
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.icons.MilanCardIcon
import com.milan.b01.ui.icons.MilanIcon
import com.milan.b01.ui.icons.MilanIconKind
import com.milan.b01.ui.theme.MilanBorder
import com.milan.b01.ui.theme.MilanSecondary
import com.milan.b01.ui.theme.MilanSurfaceHigh
import com.milan.b01.ui.theme.MilanTertiary
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanBackground

/**
 * 车身分区：默认态只显示控制卡，开合异常/未知时才展开状态卡。
 *
 * `SectionHeader("车身")` 的 trailing 已经写着“全部关闭/部分状态未知”，
 * 再把四个“已关闭”格子画一遍只是重复确认；异常时才需要定位到具体舱门。
 */
@Composable
internal fun BodySection(
    status: VehicleStatus,
    running: String?,
    wide: Boolean = false,
    onControl: (ControlCommand) -> Unit,
) {
    val showState = !bodyAllClosed(status)
    if (wide && showState) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(HomeDensity.gap),
        ) {
            Box(Modifier.weight(1f)) { BodyStateCard(status) }
            Box(Modifier.weight(1f)) { BodyControlCard(status, running, onControl) }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(HomeDensity.gap)) {
            if (showState) BodyStateCard(status)
            BodyControlCard(status, running, onControl)
        }
    }
}

@Composable
private fun BodyStateCard(status: VehicleStatus) {
    MilanCard(padding = HomeDensity.card) {
        HomeCardHead(MilanIconKind.Car, "开合状态")
        Spacer(Modifier.height(HomeDensity.head))
        Row(horizontalArrangement = Arrangement.spacedBy(HomeDensity.row)) {
            HomeOpenStateCell(
                icon = MilanIconKind.Car,
                label = "车门",
                open = doorsOpen(status),
                modifier = Modifier.weight(1f),
            )
            HomeOpenStateCell(
                icon = MilanIconKind.Window,
                label = "车窗",
                open = status.windowOpen,
                modifier = Modifier.weight(1f),
            )
            HomeOpenStateCell(
                icon = MilanIconKind.TrunkClosed,
                label = "后备箱",
                open = StatusMapper.trunkOpen(status.signals),
                modifier = Modifier.weight(1f),
            )
            HomeOpenStateCell(
                icon = MilanIconKind.Car,
                label = "前舱",
                open = hoodOpen(status),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BodyControlCard(
    status: VehicleStatus,
    running: String?,
    onControl: (ControlCommand) -> Unit,
) {
    val windowsOpen = status.windowOpen
    val trunkOpen = StatusMapper.trunkOpen(status.signals)
    val windowCommand = windowsOpen?.let { open ->
        ControlCommands.byLabel(if (open) "车窗全关" else "车窗通风")
    }
    val trunkCommand = trunkOpen?.let { open ->
        ControlCommands.byLabel(if (open) "关后备箱" else "开后备箱")
    }
    val sentryOn = status.sentryOn
    // 哨兵同样是三态：没上报时不能默认“关着”然后发“开哨兵”。
    val sentryCommand = sentryOn?.let { on ->
        ControlCommands.byLabel(if (on) "关哨兵" else "开哨兵")
    }
    val sentryBusy = sentryCommand != null && running == sentryCommand.label
    MilanCard(padding = HomeDensity.card) {
        HomeCardHead(MilanIconKind.Car, "车身控制")
        Spacer(Modifier.height(4.dp))
        BodyActionRow(
            icon = MilanIconKind.Window,
            label = windowCommand?.label ?: "车窗状态未知",
            busy = windowCommand != null && running == windowCommand.label,
            enabled = running == null && windowCommand != null,
            onClick = { windowCommand?.let(onControl) },
        )
        BodyActionRow(
            icon = if (trunkOpen == true) MilanIconKind.Trunk else MilanIconKind.TrunkClosed,
            label = trunkCommand?.label ?: "后备箱状态未知",
            busy = trunkCommand != null && running == trunkCommand.label,
            enabled = running == null && trunkCommand != null,
            onClick = { trunkCommand?.let(onControl) },
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MilanCardIcon(
                MilanIconKind.Shield,
                size = 16.dp,
                tint = if (sentryOn == true) MilanText else MilanSecondary,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "哨兵模式",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MilanText,
            )
            Spacer(Modifier.weight(1f))
            if (sentryBusy) {
                LoadingIndicator(color = MilanText, modifier = Modifier.size(18.dp))
            } else {
                Text(
                    when (sentryOn) {
                        true -> "已开启"
                        false -> "已关闭"
                        null -> "状态未知"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MilanTertiary,
                )
            }
            Spacer(Modifier.width(10.dp))
            Switch(
                checked = sentryOn == true,
                onCheckedChange = { checked ->
                    if (running == null) {
                        ControlCommands.byLabel(if (checked) "开哨兵" else "关哨兵")?.let(onControl)
                    }
                },
                enabled = running == null && sentryCommand != null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MilanBackground,
                    checkedTrackColor = MilanText,
                    uncheckedThumbColor = MilanSecondary,
                    uncheckedTrackColor = MilanSurfaceHigh,
                    uncheckedBorderColor = MilanBorder,
                ),
            )
        }
    }
}

/** 车身动作行：特斯拉式“图标 + 标题 + chevron”，整行可点，不再用小方块包两层。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BodyActionRow(
    icon: MilanIconKind,
    label: String,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled && !busy, onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MilanCardIcon(icon, size = 16.dp, tint = if (enabled) MilanSecondary else MilanTertiary)
        Spacer(Modifier.width(10.dp))
        Text(
            if (busy) "执行中" else label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = if (enabled || busy) MilanText else MilanTertiary,
            modifier = Modifier.weight(1f),
        )
        if (busy) {
            LoadingIndicator(color = MilanText, modifier = Modifier.size(18.dp))
        } else {
            MilanIcon(MilanIconKind.Chevron, size = 14.dp, tint = MilanTertiary, strokeWidth = 1.8.dp)
        }
    }
}

/** 四门中任意一扇有打开证据就是“未关”；只有四扇都明确关闭才算“已关闭”。 */
internal fun doorsOpen(status: VehicleStatus): Boolean? {
    val states = listOf(
        "lbcmDriverDoorStatus",
        "rbcmDriverDoorStatus",
        "lbcmLeftRearDoorStatus",
        "rbcmRightRearDoorStatus",
    ).map { StatusMapper.parseBool(status.signals[it]) }
    if (states.any { it == true }) return true
    return if (states.all { it == false }) false else null
}

/** 前舱有两个厂商信号名，任一打开即为打开；任一明确关闭即可报关闭，两个都缺失才 unknown。 */
internal fun hoodOpen(status: VehicleStatus): Boolean? {
    val states = listOf("hoodStatus", "fbcmHoodStatus")
        .map { StatusMapper.parseBool(status.signals[it]) }
    if (states.any { it == true }) return true
    return if (states.any { it == false }) false else null
}
