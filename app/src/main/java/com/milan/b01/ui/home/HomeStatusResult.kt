package com.milan.b01.ui.home

import com.milan.b01.data.StatusSnapshot
import com.milan.b01.domain.VehicleStatusResult

/**
 * 一轮车况请求结束后，首页状态的唯一映射入口。
 *
 * 从 [HomeViewModel] 抽出来有两个原因：
 * 1. 这一段只做"结果 → 不可变状态"，没有协程、会话或网络副作用，可以纯 JVM 测；
 * 2. 首页 ViewModel 已经接近 400 行基线，继续把五个分支的字段清空/保留规则塞在
 *    `when` 里，下一次改状态字段很容易漏掉某个分支。
 *
 * 规则保持不变：
 * - 成功时保留用户正在看的控车文案；镜像里的跨进程文案只在本地没有时补入；
 * - 未登录/无车时必须清掉上一台车的状态与控车标记，不能留下可点但静默失败的卡片；
 * - 网络失败保留上一份车况，只把错误文案展示出来，不清空画面。
 */
internal fun HomeUiState.afterStatusResult(
    result: VehicleStatusResult,
    mirrorSnapshot: StatusSnapshot? = null,
): HomeUiState = when (result) {
    is VehicleStatusResult.Loaded -> copy(
        loading = false,
        refreshing = false,
        vehicle = result.snapshot.vehicle,
        status = result.snapshot.effective,
        error = null,
        updatedAtMs = result.snapshot.observed.capturedAtMs,
        statusSource = HomeStatusSource.CLOUD,
        // 每轮刷新后同步“待裁决”标记：它由 UseCase 里的裁决流程写入/清除。
        uncertainCommand = mirrorSnapshot?.uncertainLabel,
        verification = mirrorSnapshot?.verification,
        verificationExtraCount = mirrorSnapshot?.verificationExtraCount ?: 0,
        controlMessage = controlMessage ?: mirrorSnapshot?.controlMessage,
        controlFailed = if (controlMessage != null) {
            controlFailed
        } else {
            mirrorSnapshot?.controlFailed == true
        },
    )

    VehicleStatusResult.NotLoggedIn -> copy(
        loading = false,
        refreshing = false,
        error = "登录已失效，请重新登录",
        vehicle = null,
        status = null,
        updatedAtMs = 0,
        uncertainCommand = null,
        verification = null,
        verificationExtraCount = 0,
        controlMessage = null,
        controlFailed = false,
        runningCommand = null,
        pendingCommand = null,
    )

    is VehicleStatusResult.NoVehicle -> copy(
        loading = false,
        refreshing = false,
        error = result.message,
        // 车都没选/列表为空时不能留下上一台车的状态，否则卡片仍可点、点了却静默返回。
        vehicle = null,
        status = null,
        updatedAtMs = 0,
        uncertainCommand = null,
        verification = null,
        verificationExtraCount = 0,
        controlMessage = null,
        controlFailed = false,
        runningCommand = null,
        pendingCommand = null,
    )

    is VehicleStatusResult.Failed -> copy(
        loading = false,
        refreshing = false,
        error = result.message,
    )
}
