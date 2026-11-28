package com.milan.b01.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.milan.b01.util.ignoreFailure
import java.util.concurrent.TimeUnit

/**
 * 控车 Work 的唯一命名与入队规则。
 *
 * 工作名从“按指令名”改成“按队列 id”：队列里每一行就是一个待执行的指令，
 * 用 `milan_control_<id>` 之后，**重放同一行**会被 [ExistingWorkPolicy.KEEP] 天然去重
 * （WorkManager 看到同名未完成 Work 就不插新的），而不同行/不同指令互不干扰。
 *
 * 若继续用指令名做工作名，就会出现「原入队（按指令名）已排队 + 重放（按 id）再插一份」
 * 这种同一行跑两遍的情况——对门锁这类非幂等动作是实打实的问题。
 *
 * 放在 `work` 包而不是 `domain`：它只负责 WorkManager 的调度细节，
 * domain 通过 [com.milan.b01.domain.BackgroundTasks] 端口表达“排一条控车”的意图。
 */
object ControlWork {

    private const val PREFIX = "milan_control_"

    /** 退出登录时按这个 tag 取消所有控车 Work。 */
    const val TAG = "milan_control_work"

    fun nameFor(pendingId: Long): String = "$PREFIX$pendingId"

    fun enqueue(context: Context, pendingId: Long, label: String) {
        // 系统入口（首页、磁贴、小组件）都会走到这里。WorkManager 未初始化时
        // getInstance 会抛 IllegalStateException；不能因为一次调度失败把进程带崩。
        // 失败时队列行仍是 PENDING，下一次回前台/周期 Worker 的 Replay 会再排一次。
        ignoreFailure {
            WorkManager.getInstance(context).enqueueUniqueWork(
                nameFor(pendingId),
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ControlWorker>()
                    // 没网时不要白白把 PENDING 跑成 FAILED：留在队列里等网络恢复，
                    // 由 WorkManager 的联网约束重新调度。
                    // 这里刻意不加 requiresBatteryNotLow：控车是用户当场发起的安全动作，
                    // 低电量时必须仍能执行解锁/上锁；耗电约束只加在后台车况刷新上。
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build(),
                    )
                    // 加速执行：小组件/磁贴点下去必须马上走，不能等 WorkManager 的
                    // 批处理窗口。非加速的一次性 Work 在 Doze、App Standby 或 ROM 省电
                    // 策略下可能压几分钟，用户只会看到桌面一直停在“已排队”。
                    // 配额用完时降级为普通调度，仍受上面的联网约束保护。
                    .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                    // 真正发送失败后的退避：第一次 30 秒，之后指数增长；
                    // 次数由 ControlQueue.markRetry 控制，超过 3 次直接 FAILED。
                    // 后入队 Worker 遇到更早活动行时也返回 Result.retry：WorkManager
                    // 会按同一个退避策略重新调度它，而不是 success 后把行留在 PENDING。
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .addTag(TAG)
                    .setInputData(
                        workDataOf(
                            ControlWorker.KEY_COMMAND to label,
                            ControlWorker.KEY_PENDING_ID to pendingId,
                        ),
                    )
                    .build(),
            )
        }
    }
}
