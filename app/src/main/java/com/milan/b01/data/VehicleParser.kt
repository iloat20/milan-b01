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
                found += Vehicle(
                    vin = vin,
                    carType = carType,
                    nickname = nickname,
                    capabilities = VehicleCapabilities(
                        abilities = flags(node, "abilities", "ability"),
                        rights = flags(node, "rights", "right", "permissions", "permission"),
                        moduleRights = flags(node, "moduleRights", "module_rights", "moduleRight"),
                        funcConfig = flags(node, "funcConfig", "funcConfigs", "functionConfig"),
                    ),
                )
            }
        return found
    }

    /**
     * 云端字段形状不稳定：可能是 `["seat_heat"]`、`{"seat_heat": true}`，
     * 也可能是 `{"name": "seat_heat"}` / 逗号串。这里只提取“键/名称”，
     * 解析不到就空集合，让调用方回退到信号，不把客户端猜的能力当成事实。
     */
    private fun flags(node: JSONObject, vararg keys: String): Set<String> {
        val out = LinkedHashSet<String>()
        keys.forEach { key ->
            val value = node.opt(key) ?: return@forEach
            collectFlags(value, out)
        }
        return out
    }

    private fun collectFlags(value: Any?, out: MutableSet<String>) {
        when (value) {
            is JSONArray -> (0 until value.length()).forEach { collectFlags(value.opt(it), out) }

            is JSONObject -> {
                // 对象既可能用键表达能力，也可能用 name/code 等字段表达。
                // `id` 可能是纯数字权限位，不能当成语义能力名，否则会误判“已知且不支持”。
                listOf("name", "code", "key", "type", "ability", "right")
                    .mapNotNull { value.optString(it).takeIf { text -> text.isNotBlank() && !text.isNumericToken() } }
                    .forEach { out += it }
                value.keys().forEach { key ->
                    if (key.isNumericToken() || key == "id") return@forEach
                    when (val flag = value.opt(key)) {
                        is Boolean -> if (flag) out += key

                        is Number -> if (flag.toInt() != 0) out += key

                        is String -> {
                            if (flag.equals("true", true) || flag == "1") out += key
                        }
                    }
                }
            }

            is String -> value.split(',', ';', '|')
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.isNumericToken() }
                .forEach { out += it }
        }
    }

    /** 纯数字更像权限位/枚举 id，不是 `seat_heat` 这类可读能力名。 */
    private fun String.isNumericToken(): Boolean = toLongOrNull() != null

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
