package com.milan.b01.spike.appstate

import androidx.appstate.statestore.StateStore
import androidx.appstate.datastore.PersistToDataStore
import androidx.appstate.statestore.StateStoreKey
import kotlinx.serialization.Serializable

/**
 * 验证用的车况快照：字段集是 :app 中 `StatusSnapshot` 的子集。
 *
 * 为什么只取子集：本次只验证两件事（进程死亡后能否恢复、受限上下文能否读），
 * 不验证字段语义。真实迁移时 `StatusSnapshot` 必须整体改成 `@Serializable`，
 * 那是迁移成本，不属于本次判据。
 */
@Serializable
data class VehicleStatusSnapshot(
    val vin: String = "",
    val soc: Int = -1,
    val rangeKm: Int = -1,
    val charging: Boolean = false,
    val locked: Boolean = false,
    val updatedAtMs: Long = 0L,
) {
    companion object {
        val EMPTY = VehicleStatusSnapshot()
    }
}

/**
 * 持久化 key。
 *
 * alpha03 起 `PersistToDataStore` 泛型化并要求显式 `name` / `serializer`，
 * 因此不再依赖 `key::class.qualifiedName` 推断存储名；key 仍需是具名类。
 */
object VehicleStatusKey :
    StateStoreKey<VehicleStatusSnapshot>(VehicleStatusSnapshot.EMPTY),
    PersistToDataStore<VehicleStatusSnapshot> {
    /** 1.0.0-alpha03 起持久化名与序列化器必须由 key 显式提供，不再从类名推断。 */
    override val name: String = "vehicle_status"
    override val serializer = VehicleStatusSnapshot.serializer()
}

/** 创建 store 的唯一入口：先登记 key，再交给 syncToDataStore。 */
fun newStore(): StateStore = StateStore().apply { getState(VehicleStatusKey) }
