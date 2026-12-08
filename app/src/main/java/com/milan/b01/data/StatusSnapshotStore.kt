package com.milan.b01.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

private val K = StatusMirrorKeys

/**
 * 车况快照的读写与内存缓存。
 *
 * 快照是"车现在是什么样"，与控车相位分开：[ControlPhaseStore] 写相位时会让这里的
 * 缓存失效，下一次 [peek] 才会读到新相位。
 *
 * [peek] 必须是同步的：Quick Settings 的 TileService 与 Glance 的 RemoteViews
 * 都只能同步取数，异步化会破坏首帧。因此这里用 SharedPreferences + 1 秒内存缓存，
 * 而不是 DataStore。
 */
internal object StatusSnapshotStore {

    private data class CacheEntry(val atMs: Long, val snapshot: StatusSnapshot?)

    private val cacheLock = Any()

    @Volatile
    private var cacheEntry: CacheEntry? = null

    /**
     * 在进程启动的 IO 线程预热 SharedPreferences。
     *
     * [peek] 仍要在主线程同步取数；第一次 `getSharedPreferences` 会触发磁盘加载，
     * 这里先把文件读进内存，后续磁贴/首页读到的就是内存里的同一份。
     */
    fun warm(context: Context) {
        val prefs = K.prefs(context)
        LegacyControlKeyMigrator.migrate(prefs)
        prefs.all
        invalidate()
    }

    /** 清空镜像（设置里的“清空本地缓存”）。 */
    fun clear(context: Context) {
        K.prefs(context).edit { clear() }
        ControlStateStore.commit(context, "status:clear")
    }

    fun invalidate() {
        synchronized(cacheLock) { cacheEntry = null }
    }

    /**
     * 写快照；返回是否真的写入了。
     *
     * 写入侧拒绝“比镜像更旧的服务端帧”：即使上层串行化漏掉一条路径，
     * 弱网下晚返回的旧响应也不能把小组件的时间戳和锁态打回上一帧。
     * 只比较同为 [CapturedAtSource.SERVER] 的帧；接收时间回退值不参与，
     * 否则“本机刚收到”会被误判成更新。
     *
     * 只拒绝 [MAX_BACKWARD_MS] 以内的回退：更大的回退更像车机/服务端时钟校正，
     * 如果也拒绝，镜像会一直冻结到时钟追上旧时间。接受它，下一轮刷新自然纠正。
     */
    fun write(context: Context, snapshot: StatusSnapshot): Boolean {
        val prefs = K.prefs(context)
        if (isOlderThanStored(prefs, snapshot)) return false
        prefs.edit {
            putString(K.KEY_NAME, snapshot.name)
            putString(K.KEY_VIN, snapshot.vin)
            putInt(K.KEY_SOC, snapshot.soc ?: -1)
            putInt(K.KEY_RANGE, snapshot.rangeKm ?: -1)
            putBoolean(K.KEY_CHARGING, snapshot.charging)
            putInt(K.KEY_CHARGE_STATE, snapshot.chargeState ?: -1)
            // 后备箱同样是三态：未知时删键，不要存 false 冒充"关着"。
            val trunk = snapshot.trunkOpen
            if (trunk == null) remove(K.KEY_TRUNK) else putInt(K.KEY_TRUNK, if (trunk) 1 else 0)
            val ac = snapshot.acOn
            if (ac == null) remove(K.KEY_AC_ON) else putInt(K.KEY_AC_ON, if (ac) 1 else 0)
            val window = snapshot.windowOpen
            if (window == null) remove(K.KEY_WINDOW) else putInt(K.KEY_WINDOW, if (window) 1 else 0)
            val sentry = snapshot.sentryOn
            if (sentry == null) remove(K.KEY_SENTRY) else putInt(K.KEY_SENTRY, if (sentry) 1 else 0)
            val locked = snapshot.locked
            if (locked == null) remove(K.KEY_LOCKED) else putInt(K.KEY_LOCKED, if (locked) 1 else 0)
            putLong(K.KEY_UPDATED, snapshot.updatedAtMs)
            putLong(K.KEY_RECEIVED, snapshot.receivedAtMs)
            putString(K.KEY_CAPTURED_SOURCE, snapshot.capturedAtSource.name)
            // 明细用字符串存：null 就删键，避免用 0 冒充"没上报"。
            snapshot.odometerKm?.let { putString(K.KEY_ODOMETER, it.toString()) } ?: remove(K.KEY_ODOMETER)
            snapshot.insideTempC?.let { putString(K.KEY_INSIDE_TEMP, it.toString()) } ?: remove(K.KEY_INSIDE_TEMP)
            snapshot.gear?.let { putString(K.KEY_GEAR, it) } ?: remove(K.KEY_GEAR)
            snapshot.chargeRemainMinutes?.let { putString(K.KEY_REMAIN, it.toString()) } ?: remove(K.KEY_REMAIN)
            snapshot.speedKmh?.let { putString(K.KEY_SPEED, it.toString()) } ?: remove(K.KEY_SPEED)
            snapshot.latitude?.let { putString(K.KEY_LAT, it.toString()) } ?: remove(K.KEY_LAT)
            snapshot.longitude?.let { putString(K.KEY_LON, it.toString()) } ?: remove(K.KEY_LON)
            // 四条胎压固定位置、逗号分隔，缺项留空——小组件和首页都按 4 个位置消费。
            putString(
                K.KEY_TYRES,
                (0 until K.TYRE_COUNT).joinToString(",") { i ->
                    snapshot.tyrePressures.getOrNull(i)?.toString().orEmpty()
                },
            )
            remove(K.KEY_ERROR)
            remove(K.KEY_ERROR_AT)
        }
        ControlStateStore.commit(context, "status:write")
        return true
    }

    private fun isOlderThanStored(
        prefs: SharedPreferences,
        incoming: StatusSnapshot,
    ): Boolean {
        if (incoming.capturedAtSource != CapturedAtSource.SERVER) return false
        if (prefs.getString(K.KEY_VIN, null) != incoming.vin) return false
        if (prefs.getString(K.KEY_CAPTURED_SOURCE, null) != CapturedAtSource.SERVER.name) return false
        val storedAt = prefs.getLong(K.KEY_UPDATED, 0L)
        val backwardMs = storedAt - incoming.updatedAtMs
        return backwardMs in 1L..MAX_BACKWARD_MS
    }

    /** 超过这个回退量视为时钟校正，不再拒绝，避免镜像长期冻结。 */
    private const val MAX_BACKWARD_MS = 2 * 60_000L

    fun writeError(
        context: Context,
        message: String,
        atMs: Long,
        expectedVin: String? = null,
    ) {
        val prefs = K.prefs(context)
        val currentVin = prefs.getString(K.KEY_VIN, null).orEmpty()
        // 只有本次刷新已确认的目标 VIN 与镜像 VIN 一致时，才允许在旧车况上附加错误。
        // 目标解析失败（expectedVin 为空）或 VIN 不一致时先清空镜像：宁可显示“未同步”，
        // 也不把 A 车的错误盖在 B 车最后一次成功状态上。
        val keepStatus = !expectedVin.isNullOrBlank() && currentVin == expectedVin
        if (!keepStatus) prefs.edit { clear() }
        prefs.edit {
            putString(K.KEY_ERROR, message)
            // **不推进 KEY_UPDATED**：那是"最后一次成功数据"的时间。
            // 失败只记录错误与错误时间，否则界面会把旧数据标成刚刚同步。
            putLong(K.KEY_ERROR_AT, atMs)
        }
        ControlStateStore.commit(context, "status:error")
    }

    /**
     * 展示用快照：在原始遥测上叠加短时 effect。
     *
     * 注意：这个返回值**不能**用于控车因果证据。需要“下发前状态”的调用方必须用
     * [peekObserved]，否则会把上一次指令的乐观推断当成这次指令前的真实世界。
     */
    fun peek(context: Context): StatusSnapshot? {
        val snapshot = peekObserved(context) ?: return null
        val now = System.currentTimeMillis()
        val prefs = K.prefs(context)
        val effectAt = prefs.getLong(K.KEY_EFFECT_AT, 0L)
        val effect = prefs.getString(K.KEY_EFFECT, null)
            ?.takeIf { StatusTtl.isFresh(now, effectAt, K.EFFECT_TTL_MS) }
        val effectVin = prefs.getString(K.KEY_EFFECT_VIN, null).orEmpty()
        val effectId = prefs.getLong(K.KEY_EFFECT_ID, 0L)
        // effect 是“A 车这条指令成功”的推断，不能套到 B 车的遥测上。
        // 旧版本没有 effect VIN，按兼容策略继续应用。
        val effectMatches = effectVin.isBlank() || snapshot.vin.isBlank() || effectVin == snapshot.vin
        // 仲裁：绑定了指令 id 的 effect 在 TTL 内不被任何遥测覆盖（车唤醒中、车机时钟
        // 快/慢都不影响）；未绑定 id 的老 effect 才按采集时间比较。时间取服务端采集
        // 与本机接收的较早者，避免车机时钟差把刚翻面误判成旧数据。
        val dataAt = StatusOptimism.dataTime(
            capturedAtMs = snapshot.updatedAtMs,
            receivedAtMs = snapshot.receivedAtMs,
            capturedAtSource = snapshot.capturedAtSource,
        )
        val telemetryWins = StatusOptimism.telemetryWins(
            boundId = effectId,
            issuedAtMs = effectAt,
            nowMs = now,
            ttlMs = K.EFFECT_TTL_MS,
            dataAtMs = dataAt,
            sameVin = effectMatches,
        )
        if (effect == null || telemetryWins) return snapshot
        return ControlEffects.applyTo(snapshot, effect).copy(
            controlEffect = effect,
            controlEffectAtMs = effectAt,
        )
    }

    /**
     * 原始遥测快照（不含任何乐观 effect）。
     *
     * 缓存也只缓存这一份原始数据；[peek] 每次在它之上叠加 effect，避免“展示值”被
     * 缓存后又被 [peekObserved] 读到。
     */
    fun peekObserved(context: Context): StatusSnapshot? {
        val now = System.currentTimeMillis()
        cacheEntry?.let { cached ->
            if (StatusTtl.isFresh(now, cached.atMs, K.CACHE_TTL_MS)) return cached.snapshot
        }
        val prefs = K.prefs(context)
        // 迁移放在缓存锁之外：它只碰 SharedPreferences，不碰 cacheEntry。
        // 这样 warm（迁移 → 失效）与 peek（失效 → 迁移）不会形成锁序反转。
        LegacyControlKeyMigrator.migrate(prefs)
        return synchronized(cacheLock) {
            // 双重检查：等锁期间别的线程可能已经算好；写线程也会在同一把锁上清缓存。
            cacheEntry?.let { cached ->
                if (StatusTtl.isFresh(now, cached.atMs, K.CACHE_TTL_MS)) return@synchronized cached.snapshot
            }
            // 一次 all() 取整份键值：旧实现逐字段 getXxx，冷读要触发 30+ 次 JNI；
            // 这里既减少跨进程读取，也保证这一帧的锁止/相位/时间戳来自同一份快照。
            val values = prefs.all
            if (!values.containsKey(K.KEY_UPDATED)) {
                cacheEntry = CacheEntry(now, null)
                return@synchronized null
            }
            val vin = values.string(K.KEY_VIN).orEmpty()
            // 主待确认记录过期后，附加集合里的 label 没有独立时间戳；继续计数会让
            // “另有 N 条待确认”永久禁用所有控车按钮。主记录都不再可信时一并清掉。
            val verification = ControlVerificationStore.read(values, now, vin)
            val pendingVerifications = values.stringSet(K.controlKey(K.KEY_VERIFY_PENDING, vin))
                .orEmpty()
            if (verification == null && pendingVerifications.isNotEmpty()) {
                prefs.edit { remove(K.controlKey(K.KEY_VERIFY_PENDING, vin)) }
            }
            val verificationExtraCount = if (verification == null) 0 else pendingVerifications.size
            // 胎压是一串逗号分隔的值；旧实现每个轮位都重新 getString + split，这里只拆一次。
            val tyreParts = values.string(K.KEY_TYRES)?.split(',')
            val snapshot = StatusSnapshot(
                vin = vin,
                name = values.string(K.KEY_NAME).orEmpty().ifEmpty { "我的 B01" },
                soc = values.int(K.KEY_SOC, -1).takeIf { it >= 0 },
                rangeKm = values.int(K.KEY_RANGE, -1).takeIf { it >= 0 },
                charging = values.bool(K.KEY_CHARGING, false),
                chargeState = values.int(K.KEY_CHARGE_STATE, -1).takeIf { it >= 0 },
                trunkOpen = if (values.containsKey(K.KEY_TRUNK)) {
                    values.int(K.KEY_TRUNK, -1) == 1
                } else {
                    null
                },
                acOn = if (values.containsKey(K.KEY_AC_ON)) values.int(K.KEY_AC_ON, -1) == 1 else null,
                windowOpen = if (values.containsKey(K.KEY_WINDOW)) {
                    values.int(K.KEY_WINDOW, -1) == 1
                } else {
                    null
                },
                sentryOn = if (values.containsKey(K.KEY_SENTRY)) {
                    values.int(K.KEY_SENTRY, -1) == 1
                } else {
                    null
                },
                locked = if (values.containsKey(K.KEY_LOCKED)) {
                    values.int(K.KEY_LOCKED, -1).let { if (it < 0) null else it == 1 }
                } else {
                    null
                },
                updatedAtMs = values.long(K.KEY_UPDATED, 0L),
                receivedAtMs = values.long(K.KEY_RECEIVED, 0L),
                capturedAtSource = values.string(K.KEY_CAPTURED_SOURCE)
                    ?.let { name -> runCatching { CapturedAtSource.valueOf(name) }.getOrNull() }
                    ?: CapturedAtSource.SERVER,
                lastControlAtMs = values.long(K.controlKey(K.KEY_LAST_CONTROL_AT, vin), 0L),
                odometerKm = values.string(K.KEY_ODOMETER)?.toDoubleOrNull(),
                insideTempC = values.string(K.KEY_INSIDE_TEMP)?.toDoubleOrNull(),
                gear = values.string(K.KEY_GEAR),
                tyrePressures = (0 until K.TYRE_COUNT).map { i ->
                    tyreParts?.getOrNull(i)?.toDoubleOrNull()
                },
                chargeRemainMinutes = values.string(K.KEY_REMAIN)?.toDoubleOrNull(),
                speedKmh = values.string(K.KEY_SPEED)?.toDoubleOrNull(),
                latitude = values.string(K.KEY_LAT)?.toDoubleOrNull(),
                longitude = values.string(K.KEY_LON)?.toDoubleOrNull(),
                error = values.string(K.KEY_ERROR),
                pendingLabel = values.string(K.controlKey(K.KEY_PENDING, vin))
                    ?.takeIf {
                        StatusTtl.isFresh(
                            now,
                            values.long(K.controlKey(K.KEY_PENDING_AT, vin), 0L),
                            K.PENDING_TTL_MS,
                        )
                    },
                pendingAtMs = values.long(K.controlKey(K.KEY_PENDING_AT, vin), 0L),
                queuedLabel = values.string(K.controlKey(K.KEY_QUEUED, vin))
                    ?.takeIf {
                        val queuedAt = values.long(K.controlKey(K.KEY_QUEUED_AT, vin), 0L)
                        val queuedUntil = values.long(K.controlKey(K.KEY_QUEUED_UNTIL, vin), 0L)
                            .takeIf { until -> until > 0L }
                            ?: (queuedAt + K.PENDING_TTL_MS)
                        // 队列的 TTL 由 queuedUntil 表达（可能是 30 分钟），不能再套 2 分钟 PENDING_TTL。
                        queuedAt > 0L && now >= queuedAt && now <= queuedUntil
                    },
                uncertainLabel = values.string(K.controlKey(K.KEY_UNCERTAIN, vin))
                    ?.takeIf {
                        StatusTtl.isFresh(
                            now,
                            values.long(K.controlKey(K.KEY_UNCERTAIN_AT, vin), 0L),
                            K.UNCERTAIN_TTL_MS,
                        )
                    },
                verification = verification,
                verificationExtraCount = verificationExtraCount,
                controlMessage = values.string(K.controlKey(K.KEY_CONTROL_MESSAGE, vin)),
                controlFailed = values.bool(K.controlKey(K.KEY_CONTROL_FAILED, vin), false),
                activeControlId = ControlPhaseIdentity.activeId(values, vin),
            )
            cacheEntry = CacheEntry(now, snapshot)
            snapshot
        }
    }

    /** `SharedPreferences.all` 返回的是 `Map<String, *>`；按写入类型取值，缺失时给默认值。 */
    private fun Map<String, *>.string(key: String): String? = this[key] as? String

    private fun Map<String, *>.int(key: String, fallback: Int): Int = (this[key] as? Int) ?: fallback

    private fun Map<String, *>.long(key: String, fallback: Long): Long = (this[key] as? Long) ?: fallback

    private fun Map<String, *>.bool(key: String, fallback: Boolean): Boolean =
        (this[key] as? Boolean) ?: fallback

    private fun Map<String, *>.stringSet(key: String): Set<String>? =
        (this[key] as? Set<*>)?.mapNotNull { it as? String }?.toSet()

    /**
     * 这条指令是否会让展示快照翻到目标一侧（即 [ControlEffects] 里有可写字段）。
     *
     * 鸣笛、解锁充电枪这类没有可回读状态的指令不该留下 effect——它们翻不出任何字段，
     * 只会让"待确认/已发送"的判定多背一个幽灵状态。
     */
    fun hasDisplayEffect(label: String): Boolean =
        ControlEffects.of(label)?.hasSnapshotField == true
}
