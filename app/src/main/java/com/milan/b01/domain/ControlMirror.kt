package com.milan.b01.domain

import com.milan.b01.data.StatusSnapshot
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.VerificationPhase

/**
 * 桌面镜像端口：小组件 / 磁贴 / 首页共读的那份"控车展示状态"。
 *
 * 存在的理由只有一条：`domain` 不该为了写一条展示文案去拿 `Context`、更不该直接摸
 * `StatusMirror` 这个静态单例。端口让 UseCase 只表达"现在是什么相位"，
 * 具体落到 SharedPreferences 还是内存缓存，由外层决定。
 *
 * 实现放在 `app/di`（组合根）：`data` 不允许反向依赖 `domain`，桥接只发生在外层。
 * 所有方法都是同步的——磁贴与 Glance 需要在主线程同步拿到首帧，异步化会破坏这个契约。
 */
interface ControlMirror {

    /** 当前快照；没有写入过车况时返回 null。 */
    fun peek(): StatusSnapshot?

    /**
     * 原始遥测快照，不含展示层乐观 effect。
     *
     * 控车因果证据（preState）只能用这个口；[peek] 是给 UI/磁贴用的展示值。
     */
    fun peekObserved(): StatusSnapshot?

    /** 最近一次成功控车的乐观效果（如"上锁"）；无效果或不属于 [vin] 时返回 null。 */
    fun activeEffect(vin: String?): String?

    /**
     * [activeEffect] 的写入时刻；没有 effect、已过期或不属于 [vin] 时返回 0。
     *
     * 首页合并有效帧时要判断“effect 是否比这轮遥测更新”，不能只看标签。
     * 默认 0 让测试替身保持“无时间戳”的旧语义：调用方会按兼容策略应用 effect。
     */
    fun activeEffectAt(vin: String?): Long = 0L

    /** 当前 effect 绑定的队列行 id；0 表示老数据/未绑定，仲裁走兼容时间比较。 */
    fun activeEffectBoundId(vin: String?): Long = 0L

    /**
     * 已落库入队，但 Worker 还没被系统调度起来；[ttlMs] 必须与队列行剩余 TTL 一致。
     *
     * [pendingId] 是这次写入的本地回声 id；后续收尾只有 id 匹配才允许清掉它。
     */
    fun queue(label: String, vin: String, ttlMs: Long, pendingId: Long? = null)

    /**
     * 点击即翻：只把展示层状态翻到 [label] 的目标一侧，不声明"已执行完成"。
     *
     * 失败/未确认的收口路径（[finish]、[markUncertain]、[markSentUnconfirmed]）必须清掉它。
     */
    fun preview(label: String, vin: String, pendingId: Long? = null)

    /** 本进程内正在下发、等回执。[issuedAtMs] 是 effect 的 TTL 锚点（指令下发时刻），0 回退墙钟。 */
    fun begin(label: String, vin: String, pendingId: Long? = null, issuedAtMs: Long = 0L)

    /** 终态：成功（[failed] = false）或确定失败。 */
    fun finish(message: String?, vin: String, failed: Boolean, pendingId: Long? = null)

    /**
     * 终态一次收口（W2）：在同一次镜像写入里落相位 + effect。
     *
     * 成功保留 [effectLabel] 的目标态 effect；失败/取消撤掉本条 effect。
     * [issuedAtMs] 是指令下发时刻，作为成功 effect 的 TTL 锚点。
     */
    fun settle(
        message: String?,
        failed: Boolean,
        effectLabel: String?,
        vin: String,
        pendingId: Long? = null,
        issuedAtMs: Long = 0L,
    ) = Unit

    /** 网关/遥测确认执行成功，写入乐观效果。 */
    fun noteSuccess(label: String, vin: String, pendingId: Long? = null)

    /** "发了但不知道结果"，等剩余车况裁决；按钮应置灰。 */
    fun markUncertain(label: String, vin: String, pendingId: Long? = null)

    /** 已发出、车辆未回报执行证据；与 [markUncertain] 的区别是这条确定发出过。 */
    fun markSentUnconfirmed(
        label: String,
        reason: UnconfirmedReason,
        vin: String,
        pendingId: Long? = null,
        issuedAtMs: Long = 0L,
    )

    /** 裁决出终态，更新"待确认"卡片。 */
    fun markVerificationResult(label: String, phase: VerificationPhase, vin: String)

    /** 所有待裁决行都结案，撤掉"结果确认中"。 */
    fun resolveUncertain(vin: String)

    /** [label] 为 null 表示清空该车全部待确认记录。 */
    fun clearVerification(label: String?, vin: String)

    /**
     * 清掉一条没有 DB 活动行支撑的孤儿相位（执行中/已排队/结果确认中）。
     *
     * 只在 [com.milan.b01.domain.ReconcileControlPhasesUseCase] 发现“镜像有相位、队列没有
     * 活动行”时调用；终态“未生效/无法确认”卡片是用户还需要看到的结果，不清。
     */
    fun clearTransient(vin: String, reason: String)
}
