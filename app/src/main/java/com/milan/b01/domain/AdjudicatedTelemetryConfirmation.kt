package com.milan.b01.domain

import com.milan.b01.data.ConfirmationSource
import com.milan.b01.data.ControlReceipt
import com.milan.b01.data.ControlTelemetryConfirmation
import com.milan.b01.data.VehicleStatus
import com.milan.b01.util.runCatchingCancellable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 控车受理后的遥测佐证：网关回执只代表“指令收下了”，不一定能在轮询窗口内给出“已执行”。
 *
 * 判定前提与 [ControlAdjudication] 一致：下发前是相反状态（MISMATCH）、服务端采集时间
 * 不早于下发、目标状态成立。三条缺一不可，否则返回 null 交给后续裁决，不拿旧状态冒充成功。
 *
 * 车况读取走阻塞 HTTP，协程取消打断不了 `execute()`；因此探测放在独立作用域里，
 * 调用方只等 [budgetMs] 的墙钟预算，到点就放弃等待，避免一次卡住的 status 请求
 * 把“6 秒兜底”拖成几十秒。
 */
class AdjudicatedTelemetryConfirmation(
    private val loadStatus: suspend () -> VehicleStatus,
    private val budgetMs: Long,
    private val firstDelayMs: Long = FIRST_DELAY_MS,
    private val intervalMs: Long = POLL_INTERVAL_MS,
    private val maxAttempts: Int = MAX_ATTEMPTS,
) : ControlTelemetryConfirmation {

    override suspend fun confirm(
        commandLabel: String,
        issuedAtMs: Long,
        preState: String?,
    ): ControlReceipt? {
        // 下发前已是目标状态，或没有下发前证据：之后看到目标状态也不能归因给这次指令。
        if (preState != ControlPreState.MISMATCH) return null
        val result = CompletableDeferred<ControlReceipt?>()
        val job = TELEMETRY_SCOPE.launch {
            result.complete(runCatchingCancellable { observe(commandLabel, issuedAtMs) }.getOrNull())
        }
        return try {
            withTimeoutOrNull(budgetMs) { result.await() }
        } finally {
            // 预算到点/被网关回执取消：停止等待。阻塞中的那次 HTTP 可能还会自己结束，
            // 但它已经不再占住控车入口，也不会写任何状态。
            if (!result.isCompleted) job.cancel()
        }
    }

    private suspend fun observe(commandLabel: String, issuedAtMs: Long): ControlReceipt? {
        repeat(maxAttempts) { index ->
            delay(if (index == 0) firstDelayMs else intervalMs)
            val observed = runCatchingCancellable { loadStatus() }.getOrNull()
                ?: return@repeat
            if (!observed.hasServerCapturedAt) return@repeat
            if (observed.capturedAtMs < issuedAtMs) return@repeat
            if (ControlAdjudication.verdict(commandLabel, observed) != ControlVerdict.MATCH) {
                return@repeat
            }
            return ControlReceipt.Confirmed(
                msgId = null,
                state = "车辆状态已确认",
                source = ConfirmationSource.TELEMETRY,
            )
        }
        return null
    }

    private companion object {
        const val MAX_ATTEMPTS = 6
        const val FIRST_DELAY_MS = 300L
        const val POLL_INTERVAL_MS = 500L

        /** 独立的 IO 探测作用域：调用方到点即可返回，不必等阻塞请求收尾。 */
        val TELEMETRY_SCOPE = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
