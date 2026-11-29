package com.milan.b01.widget

import com.milan.b01.data.ChargeState

/**
 * 4×4 小组件新增两个键的文案：车窗与充电。
 *
 * 与 4×2 那四键同一套规则——**文字写车况，点下去翻到另一侧**：
 * 「车窗关」点了会通风、「未充电」点了会开始充电，图标与文字永远描述屏幕上的事实，
 * 而不是描述按钮将要做什么（否则关闭状态下会出现"开着"的格子）。
 */
internal object ControlWidgetLargeCopy {

    fun windowStateLabel(windowOpen: Boolean?): String = when (windowOpen) {
        true -> "车窗开"
        false -> "车窗关"
        null -> "车窗未知"
    }

    /** 车窗只有三档：全关 / 通风(微开) / 半开。桌面这个键只做「关 ⇄ 通风」的往返。 */
    fun windowCommandLabel(windowOpen: Boolean?): String? = when (windowOpen) {
        true -> "车窗全关"
        false -> "车窗通风"
        null -> null
    }

    /** 充电状态未知（没上报 chargeState）时不给按钮：否则会出现"点了开始充电其实已经在充"。 */
    fun chargeStateLabel(charging: Boolean, chargeState: Int?): String = when {
        chargeState == null -> "充电未知"
        charging -> "充电中"
        // 其余状态交给同一张表：故障/预约/暂停 各说各的，不能一律压成"未充电"。
        else -> ChargeState.label(chargeState)
    }

    fun chargeCommandLabel(charging: Boolean, chargeState: Int?): String? = when {
        chargeState == null -> null
        charging -> "停止充电"
        else -> "开始充电"
    }
}
