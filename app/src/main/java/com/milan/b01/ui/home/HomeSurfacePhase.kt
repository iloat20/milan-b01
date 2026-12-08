package com.milan.b01.ui.home

import com.milan.b01.data.StatusOptimism
import com.milan.b01.data.StatusSnapshot
import com.milan.b01.protocol.CommandKey

/**
 * 把进程内镜像的一帧合并进首页状态。
 *
 * 两条来源不同，合并规则也不同：
 * - **控车相位**（结果确认中 / 待确认 / 结果文案）永远以镜像为准，桌面/磁贴/Worker
 *   写完就应该立刻显示；
 * - **车况数值**（SOC、续航、位置）仍以云端帧为准，镜像里的旧遥测不能倒灌；
 * - **桌面点击的乐观翻转**（锁止/充电/空调等）只在 effect 比首页这份车况更新时才合并。
 *   否则一次普通相位提交就会把已经刷新过的云端值又按旧指令翻回去。
 *
 * 另外两条守卫：
 * - 首页还没有选中车（冷启动/刚换号）时不合并：镜像里可能还是上一个账号的相位/文案；
 * - VIN 不一致不合并：A 车的相位/effect 不能挂到 B 车的首页；
 * - 字段全相同返回原对象：StateFlow 的去重之外再省一次 Compose 重组。
 */
internal fun HomeUiState.withSurfacePhase(snapshot: StatusSnapshot?): HomeUiState {
    if (snapshot == null) return this
    val currentVin = vehicle?.vin.orEmpty()
    // 没有当前车就没有“这辆车”的首页；此时合并只会把旧账号的提示灌进新会话。
    if (currentVin.isBlank()) return this
    if (snapshot.vin.isNotBlank() && snapshot.vin != currentVin) return this

    val currentStatus = status
    val effectLabel = snapshot.controlEffect
    val mergedStatus = if (currentStatus != null &&
        effectLabel != null &&
        snapshot.controlEffectAtMs > currentStatus.receivedAtMs
    ) {
        StatusOptimism.applyTo(currentStatus, effectLabel)
    } else {
        currentStatus
    }

    if (uncertainCommand == snapshot.uncertainLabel &&
        verification == snapshot.verification &&
        verificationExtraCount == snapshot.verificationExtraCount &&
        controlMessage == snapshot.controlMessage &&
        controlFailed == snapshot.controlFailed &&
        runningCommand?.wireLabel == snapshot.pendingLabel &&
        queuedCommand == snapshot.queuedLabel &&
        pendingAtMs == snapshot.pendingAtMs &&
        mergedStatus == currentStatus
    ) {
        return this
    }
    return copy(
        uncertainCommand = snapshot.uncertainLabel,
        verification = snapshot.verification,
        verificationExtraCount = snapshot.verificationExtraCount,
        controlMessage = snapshot.controlMessage,
        controlFailed = snapshot.controlFailed,
        runningCommand = snapshot.pendingLabel?.let(CommandKey::parse),
        queuedCommand = snapshot.queuedLabel,
        pendingAtMs = snapshot.pendingAtMs,
        status = mergedStatus,
    )
}
