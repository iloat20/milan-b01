package com.milan.b01.data

import com.milan.b01.protocol.SeatKind
import com.milan.b01.protocol.SeatPosition

/** 一个座椅的当前档位：0=关，1..3=档位；null=该车没有这个信号。 */
data class SeatClimate(
    val heatLevel: Int?,
    val ventLevel: Int?,
) {
    fun levelOf(kind: SeatKind): Int? = when (kind) {
        SeatKind.HEAT -> heatLevel
        SeatKind.VENT -> ventLevel
    }

    val isKnown: Boolean get() = heatLevel != null || ventLevel != null
}

/**
 * 座舱只读模型。
 *
 * 0.9.5 参考 App 新增了 `acActualFanLevel`/`defrostStatus`/`accessoryStates` 等语义字段；
 * MILAN 不复制它的后端 DTO，而是从已有命名信号里重建同一组事实：
 * - 只展示车端确实上报过的值，缺一项就少一项，不替车编状态；
 * - 座椅档位只有在对应信号存在时才暴露控制入口，避免向不存在的硬件发命令。
 */
data class ClimateStatus(
    val setTempC: Double?,
    val fanLevel: Int?,
    /** true=自动，false=手动；模式为 off/未知时为 null。 */
    val auto: Boolean?,
    /** 制冷/制热/通风；来自 `climateMode`。 */
    val thermalLabel: String?,
    /** 内循环/外循环；来自 `recirculationMode`。 */
    val recirculationLabel: String?,
    /** 前风挡除霜是否运行中；来自 `windshieldDefrost`。 */
    val defrost: Boolean?,
    val seats: Map<SeatPosition, SeatClimate>,
) {
    /** 至少有一个座椅上报过档位，才值得在空调卡里画座椅行。 */
    val anySeatKnown: Boolean get() = seats.values.any { it.isKnown }

    fun seat(position: SeatPosition): SeatClimate? = seats[position]

    /** 一行可读摘要；只拼接已知项，全部未知时为 null。 */
    val line: String?
        get() = buildList {
            fanLevel?.let { add("风量 $it 档") }
            if (auto == true) add("自动") else if (auto == false) add("手动")
            thermalLabel?.let { add(it) }
            recirculationLabel?.let { add(it) }
        }.joinToString(" · ").takeIf { it.isNotEmpty() }
}
