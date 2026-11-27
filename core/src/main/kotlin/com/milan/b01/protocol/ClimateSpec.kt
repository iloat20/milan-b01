package com.milan.b01.protocol

/** 空调模式：自动与手动三选一，对应 state 里的 `operate` + `mode`。 */
enum class ClimateMode(val label: String) {
    AUTO("自动"),
    COOL("制冷"),
    HEAT("制热"),
    VENT("通风"),
}

/** 一条“精确设定空调”的语义参数；标签与 state 都由它生成，避免两处漂移。 */
data class ClimateSpec(
    val temperatureC: Int,
    val fanLevel: Int,
    val mode: ClimateMode,
)
