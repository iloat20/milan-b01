package com.milan.b01.data

/**
 * 把一条指令的乐观状态套到完整车况上，供首页在点击/执行中直接重绘。
 *
 * 字段映射（锁止/充电等）统一由 [ControlEffects] 定义；信号补丁仍由
 * [StatusMapper.optimisticSignals] 定义，两者按同一条 label 组合。首页如果只替换
 * signals，锁图标仍会停在旧值；桌面快照如果只改字段，则 AC/车窗等 signals 消费者
 * 又看不到变化。这里把两者一次套齐，保持同一语义。
 *
 * 放在单独文件而不是塞回 [VehicleStatus]：后者已经贴着 400 行棘轮上限，
 * 展示层推断也不该和协议字段模型继续混在一起。
 */
object StatusOptimism {

    fun applyTo(status: VehicleStatus, label: String): VehicleStatus {
        val signals = StatusMapper.optimisticSignals(status.signals, label)
        val effect = ControlEffects.of(label)
        if (effect == null && signals === status.signals) return status
        return status.copy(
            signals = signals,
            locked = effect?.locked ?: status.locked,
            chargeState = effect?.chargeState ?: status.chargeState,
        )
    }
}
