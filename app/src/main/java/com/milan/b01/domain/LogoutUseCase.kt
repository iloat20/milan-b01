package com.milan.b01.domain

import com.milan.b01.data.ControlQueue
import com.milan.b01.data.HistoryRepository
import com.milan.b01.data.OpPasswordStore
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StatusCache
import com.milan.b01.data.VehicleCapabilityStore
import com.milan.b01.protocol.MilanInflight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * 退出登录的完整清理。
 *
 * 顺序：先清会话 → 再停后台任务/在途请求 → 清敏感数据。
 * 会话是 Worker/API 的准入闸门，先清它才能让“已经排队的指令”在下一轮检查时确定失效；
 * 反过来先停 Work 再清会话，会留下一个窗口：旧 Worker 看到旧会话仍然有效并继续发送。
 *
 * 整个清理用 [NonCancellable]：用户退出时页面会切走，调用方协程可能被取消，
 * 但“退出”不能只做一半。
 */
class LogoutUseCase(
    private val session: SessionRepository,
    private val opPassword: OpPasswordStore,
    private val history: HistoryRepository,
    private val queue: ControlQueue,
    private val statusCache: StatusCache,
    private val backgroundTasks: BackgroundTasks,
    private val surfaceNotifier: SurfaceNotifier,
    /** 产品通知的去重边沿与通知栏；未注入时只做账号数据清理。 */
    private val alerts: VehicleAlertSink? = null,
    /** 账号级能力/权限缓存；不清理会让下一个账号继承上一个账号的 moduleRights。 */
    private val capabilities: VehicleCapabilityStore? = null,
) {

    /**
     * @return [LogoutResult.signedOut] 为 false 表示会话没有被清掉，界面必须保留退出弹窗；
     *         为 true 表示账号已经失效，本机清理若失败会在 message 里报告。
     */
    suspend fun execute(): LogoutResult = withContext(NonCancellable + Dispatchers.IO) {
        // 1) 会话先失效。失败就直接返回，不能假装已经退出。
        try {
            session.clear()
        } catch (e: Exception) {
            return@withContext LogoutResult(
                signedOut = false,
                message = "退出登录失败：${e.message ?: "无法清除登录会话"}",
            )
        }

        // 2) 会话已失效后，再撤 Work/HTTP。此时即使某条旧 Worker 还没被取消，
        //    它下一次读会话也会发现会话不存在，不会继续下发。
        val cleanupErrors = mutableListOf<String>()
        runCatching { backgroundTasks.cancelStatusRefresh() }
            .onFailure { cleanupErrors += "停止后台刷新失败" }
        runCatching { backgroundTasks.cancelAllControl() }
            .onFailure { cleanupErrors += "停止控车任务失败" }
        runCatching { MilanInflight.cancelAll() }
            .onFailure { cleanupErrors += "取消在途请求失败" }

        // 3) 清本机敏感数据。操作密码/队列失败必须报告：它们可能在下次登录后被再次使用。
        runCatching { opPassword.clear() }
            .onFailure { cleanupErrors += "清除操作密码失败" }
        runCatching { history.clear() }
            .onFailure { cleanupErrors += "清除历史记录失败" }
        runCatching { queue.clear() }
            .onFailure { cleanupErrors += "清除待下发指令失败" }
        runCatching { statusCache.clear() }
            .onFailure { cleanupErrors += "清除车况快照失败" }
        runCatching { capabilities?.clear() }
            .onFailure { cleanupErrors += "清除车辆能力缓存失败" }
        // 通知边沿按 VIN 持久化，不随会话失效；不在这里清，下一账号会继承上一个账号的
        // “充电中/低电量已提醒”，而旧提醒还会留在通知栏里。
        runCatching { alerts?.clear() }
            .onFailure { cleanupErrors += "清除通知状态失败" }
        runCatching { surfaceNotifier.refresh() }
            .onFailure { cleanupErrors += "刷新桌面组件失败" }

        LogoutResult(
            signedOut = true,
            message = cleanupErrors.takeIf { it.isNotEmpty() }
                ?.joinToString(prefix = "已退出登录，但本机清理未完成：", separator = "；"),
        )
    }

    /** 退出结果；本机清理失败不把已经失效的会话“恢复”成登录态。 */
    data class LogoutResult(
        val signedOut: Boolean,
        val message: String? = null,
    )

    companion object {
        /** 清理范围文案，给确认弹窗复用，避免界面和实现说法不一致。 */
        const val SCOPE_DESCRIPTION =
            "将退出当前账号，并清除本机保存的操作密码、车况快照、充电历史、历史采样与待下发指令，" +
                "同时清除车辆能力缓存、通知去重状态与通知栏提醒、停止后台刷新。界面设置与通知开关会保留。"
    }
}
