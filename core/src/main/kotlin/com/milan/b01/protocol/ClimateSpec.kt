package com.milan.b01.protocol

/**
 * 座椅位置。
 *
 * [wire] 是服务端 state JSON 里的位置值；来源为 0.9.5 参考 App 的
 * `VehicleAccessoryRequest`（`left_front/right_front/left_rear/right_rear`）。
 * 只用于**有对应座椅信号**的车辆：没有信号就不展示入口，避免把命令发到不存在的硬件。
 */
enum class SeatPosition(val wire: String, val label: String) {
    DRIVER("left_front", "主驾"),
    PASSENGER("right_front", "副驾"),
    LEFT_REAR("left_rear", "左后"),
    RIGHT_REAR("right_rear", "右后"),
}

/** 座椅功能：加热/通风使用不同的 cmdid，不能共用一条指令。 */
enum class SeatKind(val label: String, val commandId: String) {
    HEAT("加热", "301"),
    VENT("通风", "370"),
}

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

/** 一条座椅指令的语义参数。 */
data class SeatSpec(
    val position: SeatPosition,
    val kind: SeatKind,
    /** 0 = 关闭；1..3 = 档位。 */
    val level: Int,
)
