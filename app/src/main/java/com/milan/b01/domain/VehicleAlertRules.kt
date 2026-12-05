package com.milan.b01.domain

import com.milan.b01.data.AlertMemory
import com.milan.b01.data.ChargeState
import com.milan.b01.data.StatusMapper
import com.milan.b01.data.VehicleStatus

/** 产品通知类型；渠道与去重由 app 层实现。 */
enum class VehicleAlertKind {
    CHARGE_STARTED,
    CHARGE_COMPLETED,
    CHARGE_FAULT,
    SECURITY_OPEN,
    LOW_SOC,
}

data class VehicleAlert(
    val kind: VehicleAlertKind,
    val title: String,
    val message: String,
)

/** 通知开关；默认都开，但系统权限未授予时不会真的发。 */
data class AlertPreferences(
    val enabled: Boolean = true,
    val chargeEnabled: Boolean = true,
    val securityEnabled: Boolean = true,
    val lowSocEnabled: Boolean = true,
    val lowSocThreshold: Int = 20,
)

/**
 * 上一次评估留下的边沿状态由 data 层的 [AlertMemory] 持久化。
 * 规则本身只读它、返回新的它，不持有存储。
 */
data class AlertEvaluation(
    val alerts: List<VehicleAlert>,
    val memory: AlertMemory,
)

/**
 * 车况 → 通知的纯规则。
 *
 * 只做“状态边沿”提醒：开始充电、充满、故障、锁车后仍有舱门/车窗未关、低电量首次跌破阈值。
 * 不按每 30 秒轮询重复发；不把“充电中→未充电”当成断开（可能是用户主动停止或拔枪，
 * 客户端无法区分，宁可少发一条也不误报）。
 */
object VehicleAlertRules {

    fun evaluate(
        status: VehicleStatus,
        preferences: AlertPreferences,
        memory: AlertMemory,
    ): AlertEvaluation {
        val alerts = ArrayList<VehicleAlert>(4)
        val chargeState = status.chargeState
        val chargeAlerts = if (preferences.enabled && preferences.chargeEnabled) {
            chargeAlerts(status, memory.lastChargeState, chargeState)
        } else {
            emptyList()
        }
        alerts += chargeAlerts

        // 指纹无论开关都推进：关闭期间不补发旧事件，重新打开后只对“新变化”提醒。
        val securityFingerprint = securityFingerprint(status)
        if (preferences.enabled && preferences.securityEnabled &&
            securityFingerprint != null && securityFingerprint != memory.lastSecurityFingerprint
        ) {
            alerts += securityAlert(status)
        }

        val lowSoc = status.soc
        val threshold = preferences.lowSocThreshold.coerceIn(5, 50)
        val lowNow = lowSoc != null && lowSoc <= threshold
        if (preferences.enabled && preferences.lowSocEnabled && lowNow && !memory.lowSocNotified) {
            alerts += VehicleAlert(
                kind = VehicleAlertKind.LOW_SOC,
                title = "电量偏低",
                message = buildString {
                    append("剩余 ${lowSoc.toInt()}%")
                    status.rangeKm?.let { append("，续航约 ${it.toInt()} km") }
                    append("，建议尽快充电。")
                },
            )
        }

        // 只有明确回到“高于阈值 + 5%”才重新武装，避免在 20% 附近来回跳导致反复提醒。
        val nextLowNotified = when {
            lowSoc == null -> memory.lowSocNotified
            lowSoc > threshold + 5 -> false
            lowSoc <= threshold -> true
            else -> memory.lowSocNotified
        }

        return AlertEvaluation(
            alerts = alerts,
            memory = AlertMemory(
                lastChargeState = chargeState ?: memory.lastChargeState,
                lastSecurityFingerprint = securityFingerprint,
                lowSocNotified = nextLowNotified,
            ),
        )
    }

    private fun chargeAlerts(
        status: VehicleStatus,
        previous: Int?,
        current: Int?,
    ): List<VehicleAlert> {
        if (previous == null || current == null) return emptyList()
        return when {
            previous != ChargeState.CHARGING && current == ChargeState.CHARGING -> listOf(
                VehicleAlert(
                    kind = VehicleAlertKind.CHARGE_STARTED,
                    title = "开始充电",
                    message = buildString {
                        status.soc?.let { append("当前电量 ${it.toInt()}%") }
                        status.chargeRemainMinutes?.let {
                            if (isNotEmpty()) append("，")
                            append("预计 ${it.toInt()} 分钟充满")
                        }
                        if (isEmpty()) append("车辆已开始充电")
                    },
                ),
            )

            previous == ChargeState.CHARGING && current == ChargeState.COMPLETED -> listOf(
                VehicleAlert(
                    kind = VehicleAlertKind.CHARGE_COMPLETED,
                    title = "充电完成",
                    message = buildString {
                        append("电量 ${status.soc?.toInt() ?: 100}%")
                        status.rangeKm?.let { append("，续航约 ${it.toInt()} km") }
                        append("。")
                    },
                ),
            )

            previous != ChargeState.FAULT && current == ChargeState.FAULT -> listOf(
                VehicleAlert(
                    kind = VehicleAlertKind.CHARGE_FAULT,
                    title = "充电异常",
                    message = "车端报告充电故障，请打开 App 查看充电状态。",
                ),
            )

            else -> emptyList()
        }
    }

    /**
     * 锁车后才提醒“还有东西没关”；车没锁时用户通常还没离开，不需要再弹一条。
     * 指纹包含具体开合项，用户关好一项后再锁车会重新提醒剩下的。
     */
    private fun securityFingerprint(status: VehicleStatus): String? {
        if (status.locked != true) return null
        val window = status.windowOpen == true
        val trunk = StatusMapper.trunkOpen(status.signals) == true
        val doors = doorsOpen(status) == true
        if (!window && !trunk && !doors) return null
        return "locked:window=$window:trunk=$trunk:doors=$doors"
    }

    private fun securityAlert(status: VehicleStatus): VehicleAlert {
        val open = buildList {
            if (status.windowOpen == true) add("车窗")
            if (StatusMapper.trunkOpen(status.signals) == true) add("后备箱")
            if (doorsOpen(status) == true) add("车门")
        }
        return VehicleAlert(
            kind = VehicleAlertKind.SECURITY_OPEN,
            title = "车辆已上锁，但${open.joinToString("、")}未关",
            message = "请打开 App 确认，必要时远程关闭车窗或后备箱。",
        )
    }

    /** 四门中任意一扇有打开证据就是“未关”；只有四扇都明确关闭才算已关闭。 */
    private fun doorsOpen(status: VehicleStatus): Boolean? {
        val states = listOf(
            "lbcmDriverDoorStatus",
            "rbcmDriverDoorStatus",
            "lbcmLeftRearDoorStatus",
            "rbcmRightRearDoorStatus",
        ).map { StatusMapper.parseBool(status.signals[it]) }
        if (states.any { it == true }) return true
        return if (states.all { it == false }) false else null
    }
}
