package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleStatus
import com.milan.b01.domain.ControlCapability
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.protocol.CommandKey
import com.milan.b01.protocol.ControlCommands
import com.milan.b01.ui.components.MilanCard
import com.milan.b01.ui.components.MilanCircleAction
import com.milan.b01.ui.icons.MilanCardIcon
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
    vehicle: Vehicle? = null,
    gate: ControlGate,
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
            Box(Modifier.weight(1f)) { BodyControlCard(status, vehicle, gate, onControl) }
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(HomeDensity.gap)) {
            if (showState) BodyStateCard(status)
            BodyControlCard(status, vehicle, gate, onControl)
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
        // 逐窗读数：聚合那格只回答"有没有开着"，这里回答"哪一扇、开多大"。
        Spacer(Modifier.height(HomeDensity.row))
        HomeWindowRow(status.windows, modifier = Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun BodyControlCard(
    status: VehicleStatus,
    vehicle: Vehicle?,
    gate: ControlGate,
    onControl: (ControlCommand) -> Unit,
) {
    val windowsOpen = status.windowOpen
    val trunkOpen = StatusMapper.trunkOpen(status.signals)
    // 230 只有三档：0 全关、2 留缝微开、5 半开；没有全开，所以这里也不给"全开"键。
    val windowCommands = listOf(
        ControlCommands[CommandKey.Static.WINDOW_CLOSE] to "全关",
        ControlCommands[CommandKey.Static.WINDOW_VENT] to "微开",
        ControlCommands[CommandKey.Static.WINDOW_HALF] to "半开",
    )
    // 三档各自的窗位图标：全关填满、微开中段、半开只剩底部窄条。
    val windowIcons = listOf(
        MilanIconKind.WindowClosed,
        MilanIconKind.WindowAjar,
        MilanIconKind.WindowHalf,
    )
    val windowPercent = status.windows.mapNotNull { it.percent }.takeIf { it.isNotEmpty() }?.average()
    val trunkCommand = trunkOpen?.let { open ->
        ControlCommands[if (open) CommandKey.Static.TRUNK_CLOSE else CommandKey.Static.TRUNK_OPEN]
    }
    val sentryOn = status.sentryOn
    // 哨兵同样是三态：没上报时不能默认“关着”然后发“开哨兵”。
    val sentryCommand = sentryOn?.let { on ->
        ControlCommands[if (on) CommandKey.Static.SENTRY_OFF else CommandKey.Static.SENTRY_ON]
    }
    val sentryBusy = sentryCommand != null && gate.busyWith(sentryCommand)
    MilanCard(padding = HomeDensity.card) {
        HomeCardHead(MilanIconKind.Car, "车身控制")
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(HomeDensity.row),
        ) {
            windowCommands.forEachIndexed { index, (command, label) ->
                // 当前窗位只认本地百分比推定：没有百分比时三档全灰，避免画一个“猜”的选中态。
                val active = when {
                    windowPercent == null -> false
                    index == 0 -> windowsOpen == false || windowPercent <= 0.0
                    index == 1 -> windowPercent > 0.0 && windowPercent < 30.0
                    else -> windowPercent >= 30.0
                }
                MilanCircleAction(
                    label = label,
                    icon = windowIcons[index],
                    modifier = Modifier.weight(1f),
                    busy = gate.busyWith(command),
                    enabled = gate.isOpen && windowsOpen != null,
                    active = active,
                    onClick = { onControl(command) },
                )
            }
            MilanCircleAction(
                icon = if (trunkOpen == true) MilanIconKind.Trunk else MilanIconKind.TrunkClosed,
                label = trunkCommand?.label ?: "后备箱未知",
                modifier = Modifier.weight(1f),
                busy = gate.busyWith(trunkCommand),
                enabled = gate.isOpen && trunkCommand != null,
                onClick = { trunkCommand?.let(onControl) },
            )
        }
        Spacer(Modifier.height(12.dp))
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
                    if (gate.isOpen) {
                        onControl(ControlCommands[if (checked) CommandKey.Static.SENTRY_ON else CommandKey.Static.SENTRY_OFF])
                    }
                },
                enabled = gate.isOpen && sentryCommand != null,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MilanBackground,
                    checkedTrackColor = MilanText,
                    uncheckedThumbColor = MilanSecondary,
                    uncheckedTrackColor = MilanSurfaceHigh,
                    uncheckedBorderColor = MilanBorder,
                ),
            )
        }
        // 遮阳帘只在车端上报 `roofOpening` 时出现：没有这套机构的车型不该看到一个点了会失败的按钮。
        if (ControlCapability.sunshade(status, vehicle)) {
            val opening = sunshadeOpening(status)
            val shadeOpen = opening?.let { it > 0.0 }
            val shadeCommand = shadeOpen?.let {
                ControlCommands[if (it) CommandKey.Static.SHADE_CLOSE else CommandKey.Static.SHADE_OPEN]
            }
            val shadeBusy = shadeCommand != null && gate.busyWith(shadeCommand)
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MilanCardIcon(
                    MilanIconKind.Window,
                    size = 16.dp,
                    tint = if (shadeOpen == true) MilanText else MilanSecondary,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "遮阳帘",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MilanText,
                )
                Spacer(Modifier.weight(1f))
                if (shadeBusy) {
                    LoadingIndicator(color = MilanText, modifier = Modifier.size(18.dp))
                } else {
                    Text(
                        when {
                            opening == null -> "状态未知"
                            shadeOpen == true -> "开 ${opening.toInt()}%"
                            else -> "已关"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MilanTertiary,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = shadeOpen == true,
                    onCheckedChange = { checked ->
                        if (gate.isOpen) {
                            onControl(
                                ControlCommands[if (checked) CommandKey.Static.SHADE_OPEN else CommandKey.Static.SHADE_CLOSE],
                            )
                        }
                    },
                    enabled = gate.isOpen && shadeCommand != null,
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
