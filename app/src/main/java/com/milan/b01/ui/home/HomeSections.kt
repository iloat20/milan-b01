package com.milan.b01.ui.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.milan.b01.data.ChargeState
import com.milan.b01.data.VehicleStatus
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.ui.icons.MilanIconKind

/**
 * 首页的次级控制全部收进折叠行，默认只显示状态摘要；点开哪一行，
 * 才把对应卡片展开。异常只把副标题染色，不自动弹开，避免页面自己跳动。
 */
@Composable
internal fun HomeSections(
    status: VehicleStatus,
    running: String?,
    wide: Boolean,
    onControl: (ControlCommand) -> Unit,
    sinceChargeKm: Double? = null,
) {
    // 配置变更（旋转/字体缩放）后保留当前展开项，避免用户刚展开的卡片被自动收起。
    var expandedSection by rememberSaveable { mutableStateOf<String?>(null) }
    fun toggle(section: String) {
        expandedSection = if (expandedSection == section) null else section
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        HomeSectionRow(
            icon = MilanIconKind.Snowflake,
            title = "空调",
            subtitle = acSummary(status),
            expanded = expandedSection == "climate",
            onToggle = { toggle("climate") },
        ) {
            ClimateCard(status = status, running = running, onControl = onControl)
        }
        HomeSectionRow(
            icon = MilanIconKind.Car,
            title = "车门与车窗",
            subtitle = bodySummary(status),
            expanded = expandedSection == "body",
            warning = openPanels(status).isNotEmpty(),
            onToggle = { toggle("body") },
        ) {
            BodySection(
                status = status,
                running = running,
                wide = wide,
                onControl = onControl,
            )
        }
        HomeSectionRow(
            icon = MilanIconKind.Bolt,
            title = "充电",
            subtitle = chargeSummary(status),
            expanded = expandedSection == "charge",
            warning = status.chargeState == ChargeState.FAULT,
            onToggle = { toggle("charge") },
        ) {
            ChargeCard(
                status = status,
                running = running,
                wide = wide,
                onControl = onControl,
            )
        }
        HomeSectionRow(
            icon = MilanIconKind.Chart,
            title = "车辆状态",
            subtitle = vehicleSubtitle(status, sinceChargeKm),
            expanded = expandedSection == "vehicle",
            onToggle = { toggle("vehicle") },
        ) {
            VehicleFacts(status, wide = wide, sinceChargeKm = sinceChargeKm)
        }
        HomeSectionRow(
            icon = MilanIconKind.Location,
            title = "位置",
            subtitle = "查看地图与导航",
            expanded = expandedSection == "location",
            onToggle = { toggle("location") },
        ) {
            LocationCard(status)
        }
    }
}

private fun vehicleSubtitle(status: VehicleStatus, sinceChargeKm: Double?): String = buildString {
    if (isParked(status)) append("已驻车 · ")
    append(sinceChargeText(sinceChargeKm))
    append(" · 胎压 ")
    append(tyreHealthSummary(status))
}

