package com.milan.b01.domain

import com.milan.b01.data.ControlCommandTtl
import com.milan.b01.data.ControlEventOutcome
import com.milan.b01.data.ControlEventStore
import com.milan.b01.data.ControlFailure
import com.milan.b01.data.ControlFailureClassifier
import com.milan.b01.data.ControlFailureKind
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.ControlReceipt
import com.milan.b01.data.OpPasswordStore
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StoredSession
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleRepository
import com.milan.b01.data.toQueueStatus
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.util.ignoreFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 入队结果：小组件/磁贴只需要知道"接没接受"，不需要等回执。 */
sealed interface ControlDecision {
    /** [pendingId] 是队列行 id，也是这条 Work 的唯一名；重放时用它去重。 */
    data class Accepted(val command: ControlCommand, val pendingId: Long) : ControlDecision

    /** 已有指令在途/已排队（控车不是幂等操作，连点会让同一动作下发两次）。 */
    data class Ignored(val reason: String) : ControlDecision
}

/** 交互式控车的结果：首页要立刻把文案显示出来。 */
sealed interface ControlOutcome {
    data object Completed : ControlOutcome

    /**
     * 瞬时动作已发出，但车端没有可回读的目标状态。
     *
     * 它不是失败，也不能说成功：鸣笛/解锁充电枪只有“发出去”这一个可证明的事实。
     * 因此不进入 [Unconfirmed] 的 10 分钟裁决窗口，也不写乐观状态；界面显示一句
     * “已发送，无法确认执行”，随即恢复所有控车按钮。
     */
    data class Sent(val message: String) : ControlOutcome

    /**
     * 已发出/已受理，但没拿到执行证据。
     *
     * 它不是失败，也不是成功：首页不翻转车状态，只显示"已发出，待车辆确认"。
     */
    data class Unconfirmed(val reason: UnconfirmedReason) : ControlOutcome

    data class Failed(val failure: ControlFailure) : ControlOutcome {
        /** 兼容只读一句文案的调用方；归因信息在 [failure] 里。 */
        val message: String get() = failure.userMessage
    }

    /** 确定没送达但已回到队列：由 Worker 在网络恢复后补发，不是失败。 */
    data class Queued(val message: String) : ControlOutcome

    data class Ignored(val reason: String) : ControlOutcome
}

/** 发送端口：生产走 [VehicleRepository]，测试可替换成假回执。 */
fun interface ControlSender {
    suspend fun send(
        vehicle: Vehicle,
        command: ControlCommand,
        password: String,
        preState: String?,
    ): ControlReceipt
}

/**
 * 控车的唯一入口。
 *
 * 三个入口各有各的限制，但规则应当一致：
 * - 小组件 / 磁贴：系统入口不能做网络请求，只能落库 + 入队 [com.milan.b01.work.ControlWorker]；
 * - 首页：本进程内直接下发并等回执，把结果文案直接显示在卡片上。
 *
 * 与上一版的区别是"先落库再入队"：系统入口返回之后进程可能立刻被回收，
 * 而 WorkManager 的调度可能延后很久（Doze）。落一条 PENDING 的意义不是记账，
 * 而是让 [ReplayPendingCommandsUseCase] 之后能把这条指令补发出去。
 *
 * 两条路径对队列的用法不同，这是刻意的：
 * - [enqueue]：写 PENDING → 入队，等 Worker 置 RUNNING。崩溃时停在 PENDING，可以补发。
 * - [executeInline]：写 PENDING 后**立刻**置 RUNNING，再在进程内等回执。
 *   崩溃时会停在 RUNNING —— 它不在重放集合里，正好避免"可能已经下发过的指令再发一次"。
 */
class ExecuteControlCommandUseCase(
    private val mirror: ControlMirror,
    private val session: SessionRepository,
    private val vehicles: VehicleRepository,
    private val opPassword: OpPasswordStore,
    private val queue: ControlQueue,
    /** WorkManager 调度端口；由 [com.milan.b01.app.di.AppUseCases] 注入。 */
    private val backgroundTasks: BackgroundTasks,
    /** 桌面刷新端口；测试里换成空实现，避免 Robolectric 卡在 Glance。 */
    private val surfaceNotifier: SurfaceNotifier,
    /** 测试可以替换；生产固定走 [VehicleRepository]。 */
    private val sender: ControlSender = ControlSender { vehicle, command, password, preState ->
        vehicles.sendControl(vehicle.vin, vehicle.carType, command, password, preState)
    },
    /** 控车事件账本；测试可不传，生产由 [com.milan.b01.app.di.AppUseCases] 注入。 */
    private val events: ControlEventStore? = null,
) {

    /** 镜像 + 队列的单飞判定；两个入口共用，避免同一组规则各写一份后走偏。 */
    private val preflight = ControlPreflight(mirror) { vin -> queue.activeCount(vin) }

    /** 小组件、磁贴的"一键"入口：去重 → 落库 → 入队。 */
    suspend fun enqueue(command: ControlCommand): ControlDecision {
        // 镜像去重是“读-判断-写”，两个入口同时点会同时通过；进程级锁把
        // “查 activeCount + 插入 PENDING”变成一次原子判定。
        return ControlExecutionGate.mutex.withLock {
        // 镜像里还有别的待确认记录时，首页/磁贴已经据此置灰，但系统入口仍可能直接调到这里，
        // 不能只靠 UI 拦。多一条未裁决指令就多发一次控车，是真实的安全风险。
        preflight.mirrorBlockReason()?.let { return ControlDecision.Ignored(it) }

        // 没有车就没有 vehicleId 可写；提前拒绝比写一条注定失败的队列行更诚实。
        val stored = session.session.first()
        val vin = stored?.selectedVin.orEmpty()
        if (vin.isBlank()) return ControlDecision.Ignored("登录已失效，请打开 App")

        // 数据库行是跨进程的权威闸门：镜像里的 pending 可能已被别的进程清掉。
        preflight.queueBlockedReason(vin)?.let { return ControlDecision.Ignored(it) }

        // preState 是因果证据，只能读原始遥测；展示层 effect 可能来自上一条指令，
        // 用它算“下发前状态”会把上一次推断当成这次的真实起点。
        val preState = preStateOf(mirror.peekObserved(), vin, command.label)
        val pendingId = queue.enqueue(
            command,
            vin,
            preState = preState,
            sessionEpoch = stored?.sessionEpoch,
        )
        // 只标"已排队"：Worker 被系统调度起来之前，说"执行中"是骗人的。
        // 镜像只是展示层：写失败不能阻断 ControlWork 入队，否则会留下一条永远没人执行的 PENDING 行。
        ignoreFailure {
            mirror.queue(
                command.label,
                vin,
                ttlMs = ControlCommandTtl.ttlMs(command.label),
            )
        }
        backgroundTasks.enqueueControl(pendingId, command.label)
        ControlDecision.Accepted(command, pendingId)
        }
    }

    /**
     * 首页的交互式入口：本进程内下发并等待服务端回执。
     *
     * 也写队列行，理由有两个：一是控车动作在本地有痕迹（排查"点了没反应"时有据可查），
     * 二是崩溃时停在 RUNNING，重放逻辑不会把一条可能已下发的指令再发一遍。
     */
    suspend fun executeInline(vehicle: Vehicle, command: ControlCommand, password: String): ControlOutcome {
        // 首页缓存的车辆可能已落后于会话选中车；不能把 A 车的指令按 B 车会话发出去。
        // 单测可不建会话（sender 是假的），因此仅在会话存在且已选车时校验。
        val stored = try {
            session.session.first()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (stored != null && stored.selectedVin.isNotBlank() && stored.selectedVin != vehicle.vin) {
            return ControlOutcome.Ignored("车辆已切换，请刷新首页后再试")
        }
        preflight.mirrorBlockReason()?.let { return ControlOutcome.Ignored(it) }

        // 数据库行是跨进程的权威闸门：不能只靠镜像里的 pending/queued 文案。
        preflight.queueBlockedReason(vehicle.vin)?.let { return ControlOutcome.Ignored(it) }

        var preState: String? = null
        var pendingId = 0L
        var issuedAtMs = 0L
        var sessionFence: SessionFence? = null
        var earlyOutcome: ControlOutcome? = null

        // 锁只包“读 activeCount + 插入 PENDING + 原子 claim”，网络绝不放在锁里：
        // 否则一次弱网会把首页、磁贴、Worker 全部串行挡住数分钟。
        ControlExecutionGate.mutex.withLock {
            // 等锁期间用户可能已经切车/换号，插入前再核对一次当前会话。
            val live = try {
                session.session.first()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (live != null && live.selectedVin.isNotBlank() && live.selectedVin != vehicle.vin) {
                earlyOutcome = ControlOutcome.Ignored("车辆已切换，请刷新首页后再试")
                return@withLock
            }
            // 记录真正获准发送的会话身份；网络返回后与它比较，而不是只看当前账号/车辆。
            sessionFence = (live ?: stored)?.fenceFor(vehicle.vin)
            // 上面那次 activeCount 只是快速失败；真正的单飞判定必须在锁内重做，
            // 否则两个首页请求可以同时看到 0 然后各自插一条 PENDING。
            preflight.queueBlockedReason(vehicle.vin)?.let {
                earlyOutcome = ControlOutcome.Ignored(it)
                return@withLock
            }
            // 等锁期间可能又有一条指令进入“待确认”；在插入前用最新镜像再挡一次。
            // 这里不读 effect：待确认计数只依赖原始验证记录，且 preState 必须来自 observed。
            val latest = mirror.peekObserved()
            if ((latest?.verificationExtraCount ?: 0) > 0) {
                earlyOutcome = ControlOutcome.Ignored("还有待确认的控车指令，请先刷新车况")
                return@withLock
            }
            // 真正排队前的最后一帧才是“下发前状态”。锁外的快照可能已经等了几百毫秒，
            // 期间别的入口完成了一条指令，再拿旧快照算因果会把“本来就已经锁着”当成这次成功。
            preState = preStateOf(latest, vehicle.vin, command.label)
            pendingId = queue.enqueue(
                command,
                vehicle.vin,
                preState = preState,
                sessionEpoch = sessionFence?.epoch,
            )
            // 事件账本按“真正开始下发”的墙钟入窗；否则今天才结案的旧指令会被算成最近一次。
            issuedAtMs = System.currentTimeMillis()
            if (!queue.markRunning(pendingId)) {
                earlyOutcome = ControlOutcome.Ignored("这条指令已经被另一个入口接管")
                return@withLock
            }
        }
        earlyOutcome?.let { return it }

        // UI 镜像失败不该阻断控车；真正的终态以队列行为准。
        try {
            mirror.begin(command.label, vehicle.vin)
        } catch (e: Exception) {
            // 镜像只是展示层缓存；写失败时保持队列 RUNNING，后续回执仍会写终态。
        }

        return try {
            val receipt = withContext(Dispatchers.IO) {
                sender.send(vehicle, command, password, preState)
            }
            // 登出/换号/同账号重登之后，旧回执只能结旧队列行；不能写进新会话的
            // 事件账本、控车镜像和桌面，否则旧账号的结果会盖到新账号上。
            val allowed = sessionFence?.matches(liveSession()) ?: true
            when (receipt) {
                is ControlReceipt.Confirmed -> {
                    // 网关明确回执，或后备箱遥测已匹配：这才允许写成功终态。
                    queue.markFinished(pendingId, receipt.toQueueStatus())
                    if (allowed) {
                        events?.recordBestEffort(
                            pendingId,
                            vehicle.vin,
                            command.label,
                            ControlEventOutcome.CONFIRMED,
                            atMs = issuedAtMs,
                        )
                        ignoreFailure { mirror.noteSuccess(command.label, vehicle.vin) }
                        finishControl(null, vehicle.vin)
                    }
                    ControlOutcome.Completed
                }

                is ControlReceipt.AcceptedUnconfirmed -> {
                    // 瞬时动作没有可对照的遥测：进“待确认”只会占住 10 分钟窗口，
                    // 把其它控车按钮一起锁死，却永远等不到证据。明确说“已发送”后立即结案。
                    if (command.momentary) {
                        return sentWithoutProof(pendingId, vehicle.vin, command.label, issuedAtMs, allowed)
                    }
                    // 已发出但没拿到执行证据：不写 effect、不翻转任何车状态，
                    // 界面进入"已发出，待车辆确认"，等下一次遥测裁决。
                    queue.markSentUnconfirmed(pendingId)
                    if (allowed) {
                        events?.recordBestEffort(
                            pendingId,
                            vehicle.vin,
                            command.label,
                            ControlEventOutcome.UNCONFIRMED,
                            atMs = issuedAtMs,
                        )
                        ignoreFailure {
                            mirror.markSentUnconfirmed(command.label, receipt.reason, vehicle.vin)
                        }
                        surfaceNotifier.refresh()
                    }
                    ControlOutcome.Unconfirmed(receipt.reason)
                }

                is ControlReceipt.Failed -> when (receipt.failure.kind) {
                    ControlFailureKind.NOT_DELIVERED ->
                        retryOrQueue(pendingId, vehicle.vin, command.label, receipt.failure, issuedAtMs, allowed)

                    ControlFailureKind.DELIVERY_UNKNOWN -> {
                        // "可能已发出但没收到响应"不是失败：落到待确认，等遥测裁决，
                        // 否则用户会以为没发出去，再点一次就是第二次下发。
                        queue.markSentUnconfirmed(pendingId)
                        if (allowed) {
                            events?.recordBestEffort(
                                pendingId,
                                vehicle.vin,
                                command.label,
                                ControlEventOutcome.UNCONFIRMED,
                                atMs = issuedAtMs,
                            )
                            ignoreFailure {
                                mirror.markSentUnconfirmed(
                                    command.label,
                                    UnconfirmedReason.NO_CONFIRMATION,
                                    vehicle.vin,
                                )
                            }
                            surfaceNotifier.refresh()
                        }
                        ControlOutcome.Unconfirmed(UnconfirmedReason.NO_CONFIRMATION)
                    }

                    else -> {
                        // 密码/车辆条件/业务拒绝：重试也只会得到同一个结果，直接结案。
                        queue.markFinished(pendingId, ControlQueueStatus.FAILED)
                        if (allowed) {
                            events?.recordBestEffort(
                                pendingId,
                                vehicle.vin,
                                command.label,
                                ControlEventOutcome.FAILED,
                                atMs = issuedAtMs,
                            )
                            finishControl(receipt.failure.userMessage, vehicle.vin, failed = true)
                        }
                        ControlOutcome.Failed(receipt.failure)
                    }
                }
            }
        } catch (e: CancellationException) {
            // 首页这条路径同样是"不知道发没发出去"：协程被取消时，HTTP 请求可能已经到了服务端。
            withContext(NonCancellable) {
                queue.markUncertain(pendingId)
                val allowed = sessionFence?.matches(liveSession()) ?: true
                if (allowed) {
                    events?.recordBestEffort(
                        pendingId,
                        vehicle.vin,
                        command.label,
                        ControlEventOutcome.UNCONFIRMED,
                        atMs = issuedAtMs,
                    )
                    ignoreFailure { mirror.markUncertain(command.label, vehicle.vin) }
                    surfaceNotifier.refresh()
                }
            }
            throw e
        } catch (e: Exception) {
            val failure = ControlFailureClassifier.classify(e, command.label)
            val allowed = sessionFence?.matches(liveSession()) ?: true
            when (failure.kind) {
                ControlFailureKind.NOT_DELIVERED ->
                    retryOrQueue(pendingId, vehicle.vin, command.label, failure, issuedAtMs, allowed)

                ControlFailureKind.DELIVERY_UNKNOWN -> {
                    // 瞬时动作同上：可能已发出，但本来就没有可回读的状态。
                    // 不能拿“结果未知”把 10 分钟待确认窗口占住。
                    if (command.momentary) {
                        sentWithoutProof(pendingId, vehicle.vin, command.label, issuedAtMs, allowed)
                    } else {
                        queue.markSentUnconfirmed(pendingId)
                        if (allowed) {
                            events?.recordBestEffort(
                                pendingId,
                                vehicle.vin,
                                command.label,
                                ControlEventOutcome.UNCONFIRMED,
                                atMs = issuedAtMs,
                            )
                            ignoreFailure {
                                mirror.markSentUnconfirmed(
                                    command.label,
                                    UnconfirmedReason.NO_CONFIRMATION,
                                    vehicle.vin,
                                )
                            }
                            surfaceNotifier.refresh()
                        }
                        ControlOutcome.Unconfirmed(UnconfirmedReason.NO_CONFIRMATION)
                    }
                }

                else -> {
                    queue.markFinished(pendingId, ControlQueueStatus.FAILED)
                    if (allowed) {
                        events?.recordBestEffort(
                            pendingId,
                            vehicle.vin,
                            command.label,
                            ControlEventOutcome.FAILED,
                            atMs = issuedAtMs,
                        )
                        finishControl(failure.userMessage, vehicle.vin, failed = true)
                    }
                    ControlOutcome.Failed(failure)
                }
            }
        }
    }

    /** 确定没送达：计数后回到队列，交给 Worker 在网络恢复时补发。 */
    private suspend fun retryOrQueue(
        pendingId: Long,
        vin: String,
        label: String,
        failure: ControlFailure,
        issuedAtMs: Long,
        allowed: Boolean,
    ): ControlOutcome {
        val exhausted = queue.markRetry(pendingId)
        val retryRow = queue.find(pendingId)
        val status = retryRow?.status
        if (status == ControlQueueStatus.EXPIRED) {
            if (allowed) finishControl("排队已过期，未下发", vin, failed = true)
            return ControlOutcome.Ignored("指令已过期，未下发")
        }
        if (exhausted) {
            if (allowed) {
                events?.recordBestEffort(
                    pendingId,
                    vin,
                    label,
                    ControlEventOutcome.FAILED,
                    atMs = issuedAtMs,
                )
                finishControl(failure.userMessage, vin, failed = true)
            }
            return ControlOutcome.Failed(failure)
        }
        if (!allowed) {
            queue.markFinished(pendingId, ControlQueueStatus.CANCELLED)
            return ControlOutcome.Ignored("会话已切换，本次控车未补发")
        }
        val ttlMs = retryRow?.let {
            (it.expiresAtMs - System.currentTimeMillis()).coerceAtLeast(1L)
        } ?: ControlCommandTtl.ttlMs(label)
        ignoreFailure { mirror.queue(label, vin, ttlMs = ttlMs) }
        backgroundTasks.enqueueControl(pendingId, label)
        surfaceNotifier.refresh()
        // 首页、小组件、磁贴统一用“已排队”这个相位；不再把“网络不可用/没有发出”
        // 当成绿色提示条里的主文案——那会让三处看起来像三件不同的事。
        return ControlOutcome.Queued("「$label」已排队，网络恢复后自动补发。")
    }

    /** 读当前会话；网络返回后判断旧回执是否还属于发起时的会话。 */
    private suspend fun liveSession(): StoredSession? = try {
        session.session.first()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** 下发前目标状态；镜像缺失/属于另一台车时落 UNKNOWN，不允许后续“同态即成功”。 */
    private fun preStateOf(
        snapshot: com.milan.b01.data.StatusSnapshot?,
        vin: String,
        commandLabel: String,
    ): String {
        // 不能拿上一台车的镜像当本车下发前证据：旧版快照没有 vin，同样按无证据处理。
        if (snapshot == null || snapshot.vin != vin) return ControlPreState.UNKNOWN
        val status = com.milan.b01.data.StatusMapper.fromSnapshot(snapshot, vin)
        return ControlAdjudication.preStateOf(commandLabel, status)
    }

    /** 后台入口用的操作密码（磁贴/小组件没法弹窗，只能用 App 里存下的那份）。 */
    suspend fun savedPassword(): String? = opPassword.get()

    suspend fun rememberPassword(password: String) = opPassword.save(password)

    suspend fun forgetPassword() = ignoreFailure { opPassword.clear() }

    /**
     * 瞬时动作的终态：请求确实发出去过，但车端没有可回读的目标状态。
     *
     * 队列落 `UNVERIFIED` 而不是 `SENT_UNCONFIRMED`：前者是“无法证明”，不会进入裁决轮询；
     * 后者会占住待确认窗口并把所有控车按钮锁死 10 分钟，对鸣笛/解锁枪没有意义。
     */
    private suspend fun sentWithoutProof(
        pendingId: Long,
        vin: String,
        label: String,
        issuedAtMs: Long,
        allowed: Boolean,
    ): ControlOutcome.Sent {
        val message = "「$label」已发送，无法确认执行"
        queue.markFinished(pendingId, ControlQueueStatus.UNVERIFIED)
        if (allowed) {
            events?.recordBestEffort(
                pendingId,
                vin,
                label,
                ControlEventOutcome.UNCONFIRMED,
                atMs = issuedAtMs,
            )
            finishControl(message, vin)
        }
        return ControlOutcome.Sent(message)
    }

    private suspend fun finishControl(message: String?, vin: String, failed: Boolean = false) {
        // 这里的 SharedPreferences/Glance 失败只影响展示，不能反向把已经确认的控车结果改成失败。
        ignoreFailure { mirror.finish(message, vin, failed) }
        // 三个磁贴也要立刻回到可点状态，不能等 2 分钟 TTL。
        ignoreFailure { surfaceNotifier.refresh() }
    }
}
