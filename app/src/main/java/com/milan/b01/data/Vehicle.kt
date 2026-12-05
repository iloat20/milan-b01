package com.milan.b01.data

/**
 * 一台车。
 *
 * `capabilities` 是车辆列表接口返回的云端能力/账号权限；旧缓存/测试不传时为“未知”，
 * 不能因为构造时没带能力就当成“什么都不支持”。
 */
data class Vehicle(
    val vin: String,
    val carType: String,
    val nickname: String,
    val capabilities: VehicleCapabilities = VehicleCapabilities.UNKNOWN,
)
