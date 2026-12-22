package com.milan.b01.domain

import com.milan.b01.control.ControlStage
import com.milan.b01.data.ControlCommandTtl
import com.milan.b01.data.ControlEventStore
import com.milan.b01.data.ControlFailure
import com.milan.b01.data.ControlFailureKind
import com.milan.b01.data.ControlQueue
import com.milan.b01.data.ControlQueueStatus
import com.milan.b01.data.ControlReceipt
import com.milan.b01.data.ControlTimelineBus
import com.milan.b01.data.OpPasswordStore
import com.milan.b01.data.SessionRepository
import com.milan.b01.data.StoredSession
import com.milan.b01.data.UnconfirmedReason
import com.milan.b01.data.Vehicle
import com.milan.b01.data.VehicleCapabilities
import com.milan.b01.data.VehicleCapabilityStore
import com.milan.b01.data.VehicleRepository
import com.milan.b01.protocol.ControlCommand
import com.milan.b01.util.ignoreFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 入队结果：小组件/磁贴只需要知道"接没接受"，不需要等回执。
 */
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
 *
 * 回执之后的终态（成功/待确认/失败/过期/重试）全部委托给 [ControlCompletionUseCase]，
 * 与 ControlWorker 共用同一份实现，避免两条路径各写一套后逐渐漂移。
 */
class ExecuteControlCommandUseCase(
    private val mirror: ControlMirror,
    private val session: SessionRepository,
    private val vehicles: VehicleRepository,
    private val opPassword: OpPasswordStore,
    private val queue: ControlQueue,
    /** WorkManager 调度端口；由 [com.milan.b01.app.di.AppUseCases] 注入。 */
    private val backgroundTasks: BackgroundTasks,
    /** 测试可以替换；生产固定走 [VehicleRepository]。 */
    private val sender: ControlSender = ControlSender { vehicle, command, password, preState ->
        vehicles.sendControl(vehicle.vin, vehicle.carType, command, password, preState)
    },
    /** 控车事件账本；测试可不传，生产由 [com.milan.b01.app.di.AppUseCases] 注入。 */
    private val events: ControlEventStore? = null,
    /** 首页与 Worker 共用的终态实现；不传时用同一组依赖构造，测试仍可只传旧参数。 */
    private val completion: ControlCompletionUseCase =
        ControlCompletionUseCase(queue, mirror, events),
    /**
     * 准入队列：只包“查 activeCount + 插 PENDING + claim”，毫秒级。
     * 发送队列：包 HTTP 与收尾，弱网时只挡下一条发送，不挡下一次点击。
     */
    private val admissionQueue: SerialQueue = SerialQueue("control-admission"),
    private val sendQueue: SerialQueue = SerialQueue("control-send"),
    /** 按 VIN 缓存的能力/权限；系统入口不能等车辆列表网络往返。 */
    private val capabilities: VehicleCapabilityStore? = null,
    /** 事件账本入窗/claim 时刻时钟；domain 不引 android，默认走墙钟，测试可注入假时钟。 */
    private val nowMs: () -> Long = System::currentTimeMillis,
) {

    /** 镜像 + 队列的单飞判定；两个入口共用，避免同一组规则各写一份后走偏。 */
    private val preflight = ControlPreflight(mirror) { vin -> queue.activeCount(vin) }

    /** 小组件、磁贴的"一键"入口：去重 → 落库 → 入队。 */
    suspend fun enqueue(command: ControlCommand): ControlDecision {
        // 锁外先做一次镜像快速判定：发送闸门被 Worker 占着时会一直持到 HTTP 返回
        // （控制客户端超时 8 秒）。系统入口是广播回调，10 秒内不返回就会被系统掐掉，
        // 用户看到的就是"点了没反应"。镜像里已有在途指令时根本没有必要等锁。
        preflight.mirrorBlockReason()?.let { return ControlDecision.Ignored(it) }
        // 镜像去重是“读-判断-写”，两个入口同时点会同时通过；进程级准入队列把
        // “查 activeCount + 插入 PENDING”变成一次原子判定。它只做毫秒级工作，
        // 不包 HTTP：发送慢不能把下一次点击挡在队列外。
        return admissionQueue.run {
            // 拿到锁后再判一次：等锁期间可能已经有指令进入执行/待确认。
            preflight.mirrorBlockReason()?.let { return@run ControlDecision.Ignored(it) }

            // 没有车就没有 vehicleId 可写；提前拒绝比写一条注定失败的队列行更诚实。
            val stored = session.snapshot()
            val vin = stored?.selectedVin.orEmpty()
            if (vin.isBlank()) return@run ControlDecision.Ignored("登录已失效，请打开 App")

            // 系统入口没有首页那份车辆对象，只能读按 VIN 落盘的缓存。缓存为 UNKNOWN
            // （首次登录/旧版本/车辆列表暂时缺字段）时 ControlCatalog 会按未知放行，
            // 不能把“还没拿到能力”当成“车辆不支持”。
            val capability = capabilities?.load(stored?.accountId.orEmpty(), vin)
            if (capability != null) {
                val gateVehicle = Vehicle(
                    vin = vin,
                    carType = stored?.selectedCarType.orEmpty(),
                    nickname = stored?.selectedNickname.orEmpty(),
                    capabilities = capability,
                )
                ControlCatalog.blockReason(gateVehicle, command)?.let {
                    return@run ControlDecision.Ignored(it)
                }
            }

            // 数据库行是跨进程的权威闸门：镜像里的 pending 可能已被别的进程清掉。
            preflight.queueBlockedReason(vin)?.let { return@run ControlDecision.Ignored(it) }

            // preState 是因果证据，只能读原始遥测；展示层 effect 可能来自上一条指令，
            // 用它算“下发前状态”会把上一次推断当成这次的真实起点。
            val preState = preStateOf(mirror.peekObserved(), vin, command.label)
            val pendingId = queue.enqueue(
                command,
                vin,
                preState = preState,
                sessionEpoch = stored?.sessionEpoch,
            )
            ControlTimelineBus.mark(pendingId, command.label, ControlStage.SUBMIT)
            // 只标"已排队"：Worker 被系统调度起来之前，说"执行中"是骗人的。
            // 镜像只是展示层：写失败不能阻断 ControlWork 入队，否则会留下一条永远没人执行的 PENDING 行。
            ignoreFailure {
                mirror.queue(
                    label = command.label,
                    vin = vin,
                    ttlMs = ControlCommandTtl.ttlMs(command.label),
                    pendingId = pendingId,
                )
            }
            // 点击即翻：queue 那一步只写"已排队"文案，状态值还是旧的（已上锁）。
            // 这里立刻把展示层翻到目标一侧（未上锁 / 后备箱未关），不必等 Worker 的 begin。
            // 两次镜像写入各自 commit，桌面/首页由 ControlStateStore 自动通知，不再手发事件。
            ignoreFailure { mirror.preview(command.label, vin, pendingId) }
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
            session.snapshot()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (stored != null && stored.selectedVin.isNotBlank() && stored.selectedVin != vehicle.vin) {
            return ControlOutcome.Ignored("车辆已切换，请刷新首页后再试")
        }
        // 能力/权限是硬门禁：云端明确说过不支持/未授权的指令，不能等到车端拒绝才提示。
        // 这里的 status 传 null：首页路径只依赖车辆列表能力；信号门禁由 UI 和车况决定，
        // 避免把一份已经过期的镜像当成“车辆现在没有这个硬件”。
        (ControlCatalog.decide(vehicle, null, command) as? ControlAvailability.Blocked)?.let {
            return ControlOutcome.Ignored(it.message)
        }
        preflight.mirrorBlockReason()?.let { return ControlOutcome.Ignored(it) }

        // 数据库行是跨进程的权威闸门：不能只靠镜像里的 pending/queued 文案。
        preflight.queueBlockedReason(vehicle.vin)?.let { return ControlOutcome.Ignored(it) }

        var preState: String? = null
        var pendingId = 0L
        var issuedAtMs = 0L
        var sessionFence: SessionFence? = null
        var earlyOutcome: ControlOutcome? = null

        // 准入队列只包“读 activeCount + 插入 PENDING + 原子 claim”，网络绝不放在锁里：
        // 否则一次弱网会把首页、磁贴、Worker 全部串行挡住数分钟。
        //
        // 但准入段的 worker 不属于调用方协程：调用方在等锁时被取消（用户退出首页），
        // worker 仍会把 enqueue + markRunning 跑完，而 inline 路径又不排 Work，
        // 这一行就会永远停在 RUNNING，activeCount 一直挡到进程重启。
        // 因此准入段必须不可取消；若取消恰好发生在它跑完之后，补一条 UNCERTAIN 再退出。
        try {
            withContext(NonCancellable) {
                admissionQueue.run {
                    // 等锁期间用户可能已经切车/换号，插入前再核对一次当前会话。
                    val live = try {
                        session.snapshot()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (live != null && live.selectedVin.isNotBlank() && live.selectedVin != vehicle.vin) {
                        earlyOutcome = ControlOutcome.Ignored("车辆已切换，请刷新首页后再试")
                        return@run
                    }
                    // 记录真正获准发送的会话身份；网络返回后与它比较，而不是只看当前账号/车辆。
                    sessionFence = (live ?: stored)?.fenceFor(vehicle.vin)
                    // 上面那次 activeCount 只是快速失败；真正的单飞判定必须在锁内重做，
                    // 否则两个首页请求可以同时看到 0 然后各自插一条 PENDING。
                    preflight.queueBlockedReason(vehicle.vin)?.let {
                        earlyOutcome = ControlOutcome.Ignored(it)
                        return@run
                    }
                    // 等锁期间可能又有一条指令进入“待确认”；在插入前用最新镜像再挡一次。
                    // 这里不读 effect：待确认计数只依赖原始验证记录，且 preState 必须来自 observed。
                    val latest = mirror.peekObserved()
                    if ((latest?.verificationExtraCount ?: 0) > 0) {
                        earlyOutcome = ControlOutcome.Ignored("还有待确认的控车指令，请先刷新车况")
                        return@run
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
                    ControlTimelineBus.mark(pendingId, command.label, ControlStage.SUBMIT)
                    // 事件账本按“真正开始下发”的墙钟入窗；否则今天才结案的旧指令会被算成最近一次。
                    issuedAtMs = nowMs()
                    if (!queue.markRunning(pendingId)) {
                        earlyOutcome = ControlOutcome.Ignored("这条指令已经被另一个入口接管")
                        return@run
                    }
                    ControlTimelineBus.mark(pendingId, command.label, ControlStage.CLAIM, issuedAtMs)
                }
            }
        } catch (e: CancellationException) {
            // 行已经 claim 成功但调用方被取消：请求还没发出去，也可能马上要发；
            // 按“未知”收口，既不重发也不让它占住 activeCount。
            if (pendingId > 0L && earlyOutcome == null) {
                withContext(NonCancellable) {
                    val allowed = sessionFence?.matches(liveSession()) ?: true
                    completion.handleCancellation(
                        pendingId = pendingId,
                        vehicleId = vehicle.vin,
                        label = command.label,
                        issuedAtMs = issuedAtMs,
                        allowed = allowed,
                    )
                }
            }
            throw e
        }
        earlyOutcome?.let { return it }

        return sendClaimed(
            pendingId = pendingId,
            vehicle = vehicle,
            command = command,
            password = password,
            preState = preState,
            fence = sessionFence,
            issuedAtMs = issuedAtMs,
        )
    }

    /**
     * 系统入口（小组件/磁贴）入队后的"立刻跑一次"。
     *
     * 背景进程里点一下小组件，WorkManager 的 Work 可能被待机/配额压几分钟，
     * 桌面就一直停在"已排队"，用户会以为没点上。这里抢占**已经落库的 PENDING 行**，
     * 在本进程里直接发送：只 claim 不新建，所以不会和 Worker 下发两遍。
     *
     * @return [ControlOutcome.Ignored] 表示这行已被 Worker 拿走或会话已变，交给原链路收尾。
     */
    suspend fun runQueued(pendingId: Long, command: ControlCommand): ControlOutcome {
        val row = queue.find(pendingId) ?: return ControlOutcome.Ignored("指令已结束")
        if (row.status != ControlQueueStatus.PENDING || row.commandType != command.label) {
            return ControlOutcome.Ignored("已被另一入口接管")
        }
        val stored = try {
            session.snapshot()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: return ControlOutcome.Ignored("登录已失效，请打开 App")
        if (stored.selectedVin != row.vehicleId) {
            return ControlOutcome.Ignored("车辆已切换，请重新操作")
        }
        if (queue.sessionEpoch(pendingId) != stored.sessionEpoch) {
            return ControlOutcome.Ignored("登录状态已变化，请重新操作")
        }
        val password = savedPassword()
            ?: return abandon(pendingId, row.vehicleId, "还没设置操作密码，打开 MILAN 设置后再试")
        // 车直接从会话里拼：小组件回调里再走一次车辆列表接口要多一个往返，还会把延迟叠在本就急的动作上。
        val cachedCapabilities = capabilities?.load(stored.accountId, row.vehicleId)
        val vehicle = Vehicle(
            stored.selectedVin,
            stored.selectedCarType,
            stored.selectedNickname,
            capabilities = cachedCapabilities ?: VehicleCapabilities.UNKNOWN,
        )
        // 补发/旧版本 PENDING 行可能没经过 enqueue 的新门禁；执行前再判一次。
        // 缓存未知时 ControlCatalog 会放行，不能因为“没缓存”把旧行当成不支持。
        (ControlCatalog.decide(vehicle, null, command) as? ControlAvailability.Blocked)?.let {
            return abandon(pendingId, row.vehicleId, it.message)
        }
        val issuedAtMs = nowMs()
        if (!queue.markRunning(pendingId, issuedAtMs, row.preState)) {
            return ControlOutcome.Ignored("已被另一入口接管")
        }
        ControlTimelineBus.mark(pendingId, command.label, ControlStage.CLAIM, issuedAtMs)
        return sendClaimed(
            pendingId = pendingId,
            vehicle = vehicle,
            command = command,
            password = password,
            preState = row.preState,
            fence = stored.fenceFor(row.vehicleId),
            issuedAtMs = issuedAtMs,
        )
    }

    /** 起跑前的拒绝（没密码/没这辆车）：结案、清掉"已排队"、给一句能看懂的话。 */
    private suspend fun abandon(pendingId: Long, vehicleId: String, message: String): ControlOutcome {
        // 两个调用时机不一样：能力门禁在 claim 之前（PENDING），sendBody 没密码在 claim 之后
        // （RUNNING）。前者只能条件收口，后者必须覆盖自己刚 claim 的行；若已被另一入口结案，
        // 不能再把失败文案写进镜像。
        val moved = if (queue.find(pendingId)?.status == ControlQueueStatus.RUNNING) {
            queue.markFinished(pendingId, ControlQueueStatus.FAILED)
        } else {
            queue.finishIfPending(pendingId, ControlQueueStatus.FAILED)
        }
        if (!moved) return ControlOutcome.Ignored("结果已由另一入口确认")
        try {
            // finish 自己 commit，桌面由 ControlStateStore 统一通知。
            mirror.finish(message, vehicleId, failed = true, pendingId = pendingId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 展示层写失败不影响结案：队列已经是 FAILED，下次刷新会重画。
        }
        return ControlOutcome.Failed(
            ControlFailure(kind = ControlFailureKind.REQUEST_REJECTED, userMessage = message),
        )
    }

    /** 抢占队列行并写好"执行中"之后真正的发送段：首页 inline 与系统入口的"立刻跑一次"共用。 */
    private suspend fun sendClaimed(
        pendingId: Long,
        vehicle: Vehicle,
        command: ControlCommand,
        password: String,
        preState: String?,
        fence: SessionFence?,
        issuedAtMs: Long,
    ): ControlOutcome {
        // 只有发送段串行：准入已经在 executeInline/enqueue 里完成，弱网时下一条点击
        // 仍能立刻拿到“已排队”反馈，不会被这条 HTTP 挡在闸门外。
        //
        // `entered` 在 SerialQueue 的 IO worker 上写、在调用方协程里读。取消路径不经过
        // CompletableDeferred 的完成边，没有 happens-before，普通 var 可能读到过期的 false，
        // 于是“已经进入发送段”被当成“还没进入”，重复走一次 handleCancellation。
        // 高负载下偶发的用例超时正是这个窗口；AtomicBoolean 提供跨线程可见性。
        val entered = AtomicBoolean(false)
        return try {
            sendQueue.run {
                entered.set(true)
                sendBody(pendingId, vehicle, command, password, preState, fence, issuedAtMs)
            }
        } catch (e: CancellationException) {
            // 在队列里等待时被取消：这条行已经 claim 成 RUNNING，必须落 UNCERTAIN，
            // 否则会一直占着 activeCount，把后续控车挡到进程重启。
            if (!entered.get()) {
                withContext(NonCancellable) {
                    val allowed = fence?.matches(liveSession()) ?: true
                    completion.handleCancellation(
                        pendingId = pendingId,
                        vehicleId = vehicle.vin,
                        label = command.label,
                        issuedAtMs = issuedAtMs,
                        allowed = allowed,
                    )
                }
            }
            throw e
        }
    }

    private suspend fun sendBody(
        pendingId: Long,
        vehicle: Vehicle,
        command: ControlCommand,
        password: String,
        preState: String?,
        fence: SessionFence?,
        issuedAtMs: Long,
    ): ControlOutcome {
        // UI 镜像失败不该阻断控车；真正的终态以队列行为准。begin 自己 commit，
        // 桌面由 ControlStateStore 统一通知，不在发送关键路径上等 Glance。
        try {
            mirror.begin(command.label, vehicle.vin, pendingId, issuedAtMs)
            ControlTimelineBus.mark(pendingId, command.label, ControlStage.EFFECT)
        } catch (e: CancellationException) {
            // 取消必须继续向上抛；否则一个已经被取消的协程会继续把指令发出去。
            throw e
        } catch (_: Exception) {
            // 镜像只是展示层缓存；写失败时保持队列 RUNNING，后续回执仍会写终态。
        }

        return try {
            ControlTimelineBus.mark(pendingId, command.label, ControlStage.SEND)
            val receipt = withContext(Dispatchers.IO) {
                sender.send(vehicle, command, password, preState)
            }
            // 登出/换号/同账号重登之后，旧回执只能结旧队列行；不能写进新会话的
            // 事件账本、控车镜像和桌面，否则旧账号的结果会盖到新账号上。
            val allowed = fence?.matches(liveSession()) ?: true
            completion.handleReceipt(
                pendingId = pendingId,
                vehicleId = vehicle.vin,
                label = command.label,
                command = command,
                receipt = receipt,
                issuedAtMs = issuedAtMs,
                allowed = allowed,
                onRetry = { id, label -> backgroundTasks.enqueueControl(id, label) },
            ).toOutcome()
        } catch (e: CancellationException) {
            // 这条路径同样是"不知道发没发出去"：协程被取消时，HTTP 请求可能已经到了服务端。
            withContext(NonCancellable) {
                val allowed = fence?.matches(liveSession()) ?: true
                completion.handleCancellation(
                    pendingId = pendingId,
                    vehicleId = vehicle.vin,
                    label = command.label,
                    issuedAtMs = issuedAtMs,
                    allowed = allowed,
                )
            }
            throw e
        } catch (e: Exception) {
            val allowed = fence?.matches(liveSession()) ?: true
            completion.handleException(
                pendingId = pendingId,
                vehicleId = vehicle.vin,
                label = command.label,
                command = command,
                error = e,
                issuedAtMs = issuedAtMs,
                allowed = allowed,
                onRetry = { id, label -> backgroundTasks.enqueueControl(id, label) },
            ).toOutcome()
        }
    }

    /** 读当前会话；网络返回后判断旧回执是否还属于发起时的会话。 */
    private suspend fun liveSession(): StoredSession? = try {
        session.snapshot()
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
}
