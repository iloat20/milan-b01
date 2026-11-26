package com.milan.b01.data

import org.json.JSONObject

/**
 * 零跑信号表：数字信号 ID → 命名（C16 数字信号协议，B01 共用大部分键）。
 *
 * 事实来源：stephenwang1011/leapauto 的 SignalTable（实车核验过的映射）。
 * 未知键保留原样，便于后续按实车数据补充。
 */
object SignalTable {

    private const val VERIFIED_LONGITUDE_SIGNAL = "2"
    private const val VERIFIED_LATITUDE_SIGNAL = "3"

    val MAP: Map<String, String> = mapOf(
        // 电池 / 充电
        "47" to "acInputSlowCharge",
        "1204" to "soc",
        "100003" to "preciseSoc",
        "3235" to "fuelSoc",
        "1200" to "chargeRemainTime",
        "1178" to "batteryCurrent",
        "1177" to "batteryVoltage",
        "1197" to "dcInputFastCharge",
        "1149" to "chargeState",
        "1182" to "minBatteryTemp",
        "1186" to "batteryThermalRequest",
        "3736" to "chargeCompleted",
        "48" to "healthyChargeEnabled",
        "3737" to "chargeScheduleCancelledOnce",
        // 续航
        "3260" to "expectedMileage",
        "2188" to "liveRemainingRange",
        "3257" to "electricRangeStandard",
        "3262" to "rangeMode",
        "3256" to "fuelRangeStandard",
        "3258" to "combinedRangeStandard",
        "3259" to "fuelRangeDynamic",
        "3261" to "combinedRangeDynamic",
        // 行驶
        "1319" to "speed",
        "1318" to "totalMileage",
        "1010" to "gearStatus",
        "1944" to "vehicleState",
        "1480" to "parkingBrakeState",
        "6048" to "speedLimit",
        "6047" to "speedLimitUnit",
        "12054" to "speedLimitActive",
        // 位置
        "3725" to "latitude",
        "3724" to "longitude",
        // 空调
        "1938" to "acSwitch",
        "2183" to "acSetting",
        "2184" to "acSettingRight",
        "1349" to "interiorTemp",
        "1943" to "recirculationMode",
        "1945" to "windshieldDefrost",
        "1946" to "rearWindowHeating",
        "3713" to "climateMode",
        "2669" to "rapidCooling",
        "2681" to "rapidHeating",
        "1939" to "acOperateMode",
        "1941" to "acAirVolume",
        // 车窗
        "1693" to "driverWindowStatus",
        "1694" to "rightFrontWindowStatus",
        "1695" to "leftRearWindowStatus",
        "1696" to "rightRearWindowStatus",
        // 车门 / 门锁 / 前后舱
        "1298" to "driverDoorLockStatus",
        "1277" to "lbcmDriverDoorStatus",
        "1278" to "rbcmDriverDoorStatus",
        "1279" to "lbcmLeftRearDoorStatus",
        "1280" to "rbcmRightRearDoorStatus",
        "1281" to "bbcmBackDoorStatus",
        "1282" to "hoodStatus",
        "1276" to "fbcmHoodStatus",
        // 胎压
        "2646" to "leftFrontTirePressure",
        "2653" to "rightFrontTirePressure",
        "2667" to "rightRearTirePressure",
        "2660" to "leftRearTirePressure",
        "2641" to "leftFrontTirePressureState",
        "2648" to "rightFrontTirePressureState",
        "2655" to "rightRearTirePressureState",
        "2662" to "leftRearTirePressureState",
        // 电源档位
        "1256" to "bcmKeyPositionOn1",
        "1257" to "bcmKeyPositionOn2",
        "1258" to "bcmKeyPositionOn3",
        // 座椅舒适
        "2100" to "driverSeatHeating",
        "2101" to "driverSeatVentilation",
        "2118" to "passengerSeatHeating",
        "2119" to "passengerSeatVentilation",
        "1879" to "leftRearSeatHeating",
        "3727" to "leftRearSeatVentilation",
        "1880" to "rightRearSeatHeating",
        "3728" to "rightRearSeatVentilation",
        "1816" to "steeringWheelHeating",
        "1624" to "steeringWheelHeaterMinutes",
        // 安防 / 外设
        "1255" to "vehicleSecurityActive",
        "3636" to "sentryMode",
        "49" to "leftMirrorHeating",
        "50" to "rightMirrorHeating",
        "1718" to "sunroofOpening",
        "1724" to "roofOpening",
        // 车载冰箱
        "10707" to "fridgeTargetTemp",
        "10708" to "fridgeMode",
        "10709" to "fridgeSwitch",
        "10711" to "fridgeStyle",
        "10712" to "fridgeFault",
        "11189" to "fridgeParkDurationHours",
        "11190" to "fridgeParkSwitch",
        "11191" to "fridgeParkCycles",
        "11260" to "fridgeParkEndTime",
    )

    /** 数字信号 ID 解码为命名字段；命名键与已验证的位置信号原样透传。 */
    fun decode(signalMap: JSONObject): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        val keys = signalMap.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = signalMap.opt(key)?.toString() ?: continue
            putDecoded(out, key, value)
        }
        return out
    }

    /**
     * 已解码好的 `Map` 直接复用。
     *
     * 车况接口本来就把信号表解析成 `Map<String, String>`；首页每 30 秒刷新一次，
     * 没必要为了适配 `JSONObject` 再逐项 put 进去、再逐项取出来。
     */
    fun decode(signalMap: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>(signalMap.size)
        for ((key, value) in signalMap) {
            putDecoded(out, key, value)
        }
        return out
    }

    private fun putDecoded(out: MutableMap<String, String>, key: String, value: String) {
        val name = MAP[key]
        when {
            name != null -> out.putIfAbsent(name, value)
            !key.all { it.isDigit() } -> out.putIfAbsent(key, value)
            key == VERIFIED_LONGITUDE_SIGNAL -> out.putIfAbsent("longitude", value)
            key == VERIFIED_LATITUDE_SIGNAL -> out.putIfAbsent("latitude", value)
            // 未登记的数字信号原样保留：SOH、循环次数、单体温度如果真在 payload 里，
            // 不能因为还没映射就从诊断入口消失；界面按数字 ID 展示。
            else -> out.putIfAbsent(key, value)
        }
    }
}
