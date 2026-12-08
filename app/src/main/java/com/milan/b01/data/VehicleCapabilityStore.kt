package com.milan.b01.data

import android.content.Context
import androidx.core.content.edit

/**
 * 按“账号 + VIN”缓存车辆列表返回的能力/权限。
 *
 * 为什么需要它：小组件/磁贴入口是系统广播回调，不能在这里等 `listVehicles()` 的网络往返。
 * 首页/后台刷新解析车辆列表时顺手落一份，入队时同步读取；没有缓存（首次登录、旧版本）
 * 时得到 [VehicleCapabilities.UNKNOWN]，门禁按“未知”放行，绝不把没数据当成“不支持”。
 *
 * 账号参与 key 是安全边界：同一台车可能被多个账号绑定，A 账号的 moduleRights 不能
 * 拿来判断 B 账号能不能下发。退出登录时整体清空。
 */
class VehicleCapabilityStore(private val context: Context) {

    /**
     * prefs 延迟到首次读写才打开：未登录冷启动组装登录仓储时不该在主线程碰
     * `vehicle_capabilities` 文件；构造只持有 Context。
     */
    private val prefs: android.content.SharedPreferences by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /** 车辆列表解析成功后写入；同一账号下按 VIN 覆盖。 */
    fun save(accountId: String, vehicles: List<Vehicle>) {
        if (accountId.isBlank() || vehicles.isEmpty()) return
        prefs.edit {
            vehicles.forEach { vehicle ->
                val capabilities = vehicle.capabilities
                // 只有云端明确给过对应组才写；未知就删掉旧值，避免上一次登录的权限
                // 在车辆列表暂时缺字段时继续冒充“已知”。
                if (capabilities.abilitiesKnown) {
                    putStringSet(key(accountId, vehicle.vin, FIELD_ABILITIES), capabilities.abilities)
                    putStringSet(key(accountId, vehicle.vin, FIELD_FUNC_CONFIG), capabilities.funcConfig)
                } else {
                    remove(key(accountId, vehicle.vin, FIELD_ABILITIES))
                    remove(key(accountId, vehicle.vin, FIELD_FUNC_CONFIG))
                }
                if (capabilities.rightsKnown) {
                    putStringSet(key(accountId, vehicle.vin, FIELD_RIGHTS), capabilities.rights)
                    putStringSet(key(accountId, vehicle.vin, FIELD_MODULE_RIGHTS), capabilities.moduleRights)
                } else {
                    remove(key(accountId, vehicle.vin, FIELD_RIGHTS))
                    remove(key(accountId, vehicle.vin, FIELD_MODULE_RIGHTS))
                }
            }
        }
    }

    /** 入队前的同步读取；返回 [VehicleCapabilities.UNKNOWN] 表示这份缓存不能用于拒绝。 */
    fun load(accountId: String, vin: String): VehicleCapabilities {
        if (accountId.isBlank() || vin.isBlank()) return VehicleCapabilities.UNKNOWN
        return VehicleCapabilities(
            abilities = read(accountId, vin, FIELD_ABILITIES),
            funcConfig = read(accountId, vin, FIELD_FUNC_CONFIG),
            rights = read(accountId, vin, FIELD_RIGHTS),
            moduleRights = read(accountId, vin, FIELD_MODULE_RIGHTS),
        )
    }

    /** 退出登录时清掉；能力/权限是账号级数据，不能留给下一个账号。 */
    fun clear() {
        prefs.edit { clear() }
    }

    private fun read(accountId: String, vin: String, field: String): Set<String> =
        prefs.getStringSet(key(accountId, vin, field), null).orEmpty()

    private fun key(accountId: String, vin: String, field: String): String =
        "$accountId|$vin|$field"

    private companion object {
        const val PREFS_NAME = "vehicle_capabilities"
        const val FIELD_ABILITIES = "abilities"
        const val FIELD_FUNC_CONFIG = "func_config"
        const val FIELD_RIGHTS = "rights"
        const val FIELD_MODULE_RIGHTS = "module_rights"
    }
}
