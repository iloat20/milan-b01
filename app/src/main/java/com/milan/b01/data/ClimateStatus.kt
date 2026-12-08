package com.milan.b01.data

/**
 * 座舱只读模型。
 *
 * 0.9.5 参考 App 新增了 `acActualFanLevel`/`defrostStatus` 等语义字段；
 * MILAN 不复制它的后端 DTO，而是从已有命名信号里重建同一组事实：
 * 只展示车端确实上报过的值，缺一项就少一项，不替车编状态。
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
) {
    /** 一行可读摘要；只拼接已知项，全部未知时为 null。 */
    val line: String?
        get() = buildList {
            fanLevel?.let { add("风量 $it 档") }
            if (auto == true) {
                add("自动")
            } else if (auto == false) {
                add("手动")
            }
            thermalLabel?.let { add(it) }
            recirculationLabel?.let { add(it) }
        }.joinToString(" · ").takeIf { it.isNotEmpty() }
}
