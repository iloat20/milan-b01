package com.milan.b01.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 车辆列表解析。
 *
 * 车辆列表接口嵌套层级随账号/车型变化，因此按结构嗅探：递归找所有带 8 位以上 `vin` 的对象，
 * 再按 vin 去重。抽成独立对象是为了让登录页也能复用同一套解析（之前用正则数 `"vin"` 出现次数，
 * 响应里多一个 `vin` 字段就会多数）。
 */
object VehicleParser {

    fun parse(root: JSONObject): List<Vehicle> {
        val found = ArrayList<Vehicle>()
        collectObjects(root) { it.optString("vin").length >= 8 }
            .distinctBy { it.optString("vin") }
            .forEach { node ->
                val vin = node.optString("vin")
                val carType = node.optString("carType").ifEmpty { node.optString("cartype") }
                    .ifEmpty { node.optString("model") }
                val nickname = node.optString("vehicleName")
                    .ifEmpty { node.optString("carName") }
                    .ifEmpty { node.optString("nickName") }
                    .ifEmpty { node.optString("nickname") }
                    .ifEmpty { node.optString("licensePlate") }
                found += Vehicle(vin = vin, carType = carType, nickname = nickname)
            }
        return found
    }

    private fun collectObjects(root: Any?, predicate: (JSONObject) -> Boolean): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        fun walk(value: Any?) {
            when (value) {
                is JSONObject -> {
                    if (predicate(value)) out += value
                    value.keys().forEach { walk(value.opt(it)) }
                }
                is JSONArray -> (0 until value.length()).forEach { walk(value.opt(it)) }
            }
        }
        walk(root)
        return out
    }
}
