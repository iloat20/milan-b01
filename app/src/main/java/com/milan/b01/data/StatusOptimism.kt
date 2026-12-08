package com.milan.b01.data

import com.milan.b01.control.ControlEffectArbitration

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

    /**
     * effect 是否还能覆盖这帧遥测。
     *
     * 只允许 effect 覆盖它写入之前（含同一毫秒）采集的车况：一条更晚的车况已经
     * 有机会看见这次控车的结果，不能再被更早的“解锁/上锁成功”推断盖回去。
     *
     * 时间戳缺失（0）按旧数据兼容：没有采集时间就无法证明它比指令更新，
     * 保留原行为，避免升级后突然丢失乐观翻面。
     */
    fun effectCovers(dataCapturedAtMs: Long, effectAtMs: Long): Boolean =
        effectAtMs <= 0L || dataCapturedAtMs <= 0L || effectAtMs >= dataCapturedAtMs

    /**
     * 一帧遥测是否允许盖掉当前 effect；规则见 [ControlEffectArbitration]。
     *
     * 绑定了队列行 id 的 effect（新路径）在 TTL 内不被任何遥测覆盖，直到终态或 TTL 到期；
     * 未绑定 id 的老数据保留 [effectCovers] 的时间比较。
     *
     * @param boundId effect 绑定的队列行 id；0 表示老数据/无 id 兼容路径。
     * @param issuedAtMs effect 的语义锚点与 TTL 起点（指令下发时刻）。
     * @param ttlMs effect TTL。
     * @param dataAtMs [dataTime] 算出的遥测可比较时刻；0 表示时间缺失。
     * @param sameVin 遥测是否属于同一台车。
     */
    fun telemetryWins(
        boundId: Long,
        issuedAtMs: Long,
        nowMs: Long,
        ttlMs: Long,
        dataAtMs: Long,
        sameVin: Boolean,
    ): Boolean = ControlEffectArbitration.telemetryWins(
        effect = ControlEffectArbitration.Effect(
            boundId = boundId,
            issuedAtMs = issuedAtMs,
            nowMs = nowMs,
            ttlMs = ttlMs,
        ),
        telemetry = ControlEffectArbitration.Telemetry(
            dataAtMs = dataAtMs,
            sameVin = sameVin,
        ),
    )

    /**
     * 一帧遥测可用于比较的时间点：服务端采集时间与本机接收时间取更早者。
     *
     * 只取服务端时间会被车端时钟差坑：车机快 5 分钟时，刚解锁后拉到的旧快照
     * 会显示 `capturedAt` 比 effect 还新，effect 被误判过期，界面又跳回“已上锁”。
     * 只取本机接收时间则会把“指令前采集、指令后才收到”的旧快照当成新证据。
     * 取更早者：只要有一个时间点早于 effect，就还可能没看见控车结果，保留翻面。
     */
    fun dataTime(
        capturedAtMs: Long,
        receivedAtMs: Long,
        capturedAtSource: CapturedAtSource = CapturedAtSource.SERVER,
    ): Long {
        // 服务端没给采集时间：updatedAtMs 只是本机接收墙钟，不能拿它证明
        // “这帧遥测晚于 effect”。返回 0 走兼容分支，让 60 秒 effect 正常兜底。
        if (capturedAtSource != CapturedAtSource.SERVER) return 0L
        val captured = capturedAtMs.takeIf { it > 0L }
        val received = receivedAtMs.takeIf { it > 0L }
        return when {
            captured == null -> received ?: 0L
            received == null -> captured
            else -> minOf(captured, received)
        }
    }
}
