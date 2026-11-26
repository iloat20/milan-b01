package com.milan.b01.data

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 队列行所属的登录代次。
 *
 * `pending_control` 行本身不带会话身份；如果只在 Worker 启动时读当前会话，
 * 同账号登出再登录后（accountId 与 VIN 都没变）旧行会被当成新会话的指令继续下发。
 * 这里把入队时的 `sessionEpoch` 按 pendingId 存一份旁路账本：Worker/Replay 在发送前
 * 必须比对，缺失（老版本行）按不匹配处理，宁可让用户重试，也不把旧会话的指令发出去。
 *
 * 只存 epoch（单调递增、不是凭证），不存账号/手机号，避免把敏感身份再落一份明文。
 */
internal class ControlQueueSessionLedger(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("control_queue_sessions", Context.MODE_PRIVATE)

    /**
     * 必须先于 WorkManager 入队完成磁盘落盘。
     *
     * `apply` 只保证写进进程内存，进程紧接着被杀时账本会缺失，Worker 只能把这条
     * 可能合法的指令当“旧会话”取消。这里用 `commit=true` 并切到 IO，不阻塞主线程。
     */
    suspend fun remember(pendingId: Long, sessionEpoch: Long) {
        if (pendingId <= 0) return
        withContext(Dispatchers.IO) {
            prefs.edit(commit = true) { putLong(key(pendingId), sessionEpoch) }
        }
    }

    /** 老行/写入失败返回 null；调用方必须按“不属于当前会话”处理。 */
    fun epochOf(pendingId: Long): Long? {
        if (pendingId <= 0) return null
        val epoch = prefs.getLong(key(pendingId), NO_EPOCH)
        return epoch.takeIf { it != NO_EPOCH }
    }

    /** 终态/过期后删除账本；同步落盘，避免进程退出后留下孤立 epoch。 */
    suspend fun forget(pendingId: Long) {
        if (pendingId <= 0) return
        withContext(Dispatchers.IO) {
            prefs.edit(commit = true) { remove(key(pendingId)) }
        }
    }

    suspend fun clear() {
        withContext(Dispatchers.IO) {
            prefs.edit(commit = true) { clear() }
        }
    }

    private fun key(pendingId: Long) = "pending_$pendingId"

    private companion object {
        const val NO_EPOCH = Long.MIN_VALUE
    }
}
