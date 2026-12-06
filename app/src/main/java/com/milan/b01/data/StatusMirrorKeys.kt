package com.milan.b01.data

import android.content.Context
import android.content.SharedPreferences

/**
 * 镜像的键名、TTL 与 VIN 槽位规则。
 *
 * 键名是跨进程契约，也是老版本升级后的数据兼容边界：**任何 key 改名都必须先写迁移**，
 * 否则小组件/磁贴在升级后会读到一份空镜像。
 */
internal object StatusMirrorKeys {

    const val PREFS = "milan_tile_prefs"

    /** 内存快照的短 TTL：只挡住同一帧/连续重组的重复构造，写操作会立即失效。 */
    const val CACHE_TTL_MS = 1_000L

    /** "执行中"最长保留 2 分钟：Worker 被杀/进程重启后自动失效。 */
    const val PENDING_TTL_MS = 2 * 60_000L

    /** 排队的绝对截止时刻；与队列行的 expiresAtMs 对齐，旧数据缺失时回退 [PENDING_TTL_MS]。 */
    const val KEY_QUEUED_UNTIL = "control_queued_until"

    /**
     * 控车后的乐观状态最长保留 60 秒，覆盖一个完整首页轮询 + 车端遥测滞后。
     *
     * 以前是 20 秒：首页 30 秒一轮，20 秒的 effect 会在下一份车况回来前过期，
     * 桌面先跳回旧锁止值，看起来就是"小组件变得比首页慢"。
     */
    const val EFFECT_TTL_MS = 60_000L

    /**
     * 待裁决态在界面上的最长寿命：裁决窗口（10 分钟）+ 5 分钟余量。
     *
     * 裁决本身由队列负责（DB 里的行会一直留到被裁决或 7 天 TTL 清掉），
     * 这个 TTL 只是界面兜底：万一队列/刷新链路出了故障，按钮也不会被永久置灰。
     */
    const val UNCERTAIN_TTL_MS = 15L * 60 * 1000

    /**
     * "待确认"的最长寿命：裁决窗口 10 分钟 + 后台刷新最长 15 分钟 + 5 分钟余量。
     *
     * 比 UNCERTAIN 的 15 分钟长，是因为这条状态要等一次**后台**快照才能结案；
     * 若沿用 15 分钟，界面可能刚好在裁决返回前一刻自己消失，用户看不到结论。
     */
    const val VERIFICATION_TTL_MS = 30L * 60 * 1000

    /** 终态（未生效/无法确认）保留一天：够用户下次打开 App 看到，又不会长期占着卡片。 */
    const val VERIFICATION_FINAL_TTL_MS = 24L * 60 * 60 * 1000

    const val KEY_NAME = "name"
    const val KEY_VIN = "vin"
    const val KEY_SOC = "soc"
    const val KEY_RANGE = "range"
    const val KEY_CHARGING = "charging"
    const val KEY_CHARGE_STATE = "charge_state"
    const val KEY_TRUNK = "trunk_open"
    const val KEY_LOCKED = "locked_state"
    const val KEY_AC_ON = "ac_on_state"
    const val KEY_WINDOW = "window_open"
    const val KEY_SENTRY = "sentry_on"
    const val KEY_ODOMETER = "odometer_km"
    const val KEY_INSIDE_TEMP = "inside_temp_c"
    const val KEY_GEAR = "gear"
    const val KEY_TYRES = "tyre_pressures"
    const val KEY_REMAIN = "charge_remain_min"
    const val KEY_SPEED = "speed_kmh"
    const val KEY_LAT = "latitude"
    const val KEY_LON = "longitude"

    /** 胎压固定四个位置（左前/右前/左后/右后），与 [VehicleStatus.tyrePressures] 顺序一致。 */
    const val TYRE_COUNT = 4

    const val KEY_EFFECT = "control_effect"
    const val KEY_EFFECT_AT = "control_effect_at"
    const val KEY_EFFECT_VIN = "control_effect_vin"
    const val KEY_LAST_CONTROL_AT = "last_control_at"
    const val KEY_UPDATED = "updated_at"
    /** 本机收到这帧遥测的墙钟；用于抵消服务端时钟差，不参与“车况 HH:mm”显示。 */
    const val KEY_RECEIVED = "received_at"
    /** [KEY_UPDATED] 是否来自服务端；缺失按 SERVER 兼容旧快照。 */
    const val KEY_CAPTURED_SOURCE = "captured_at_source"
    const val KEY_ERROR = "error"
    const val KEY_ERROR_AT = "error_at"
    const val KEY_PENDING = "control_pending"
    const val KEY_PENDING_AT = "control_pending_at"
    const val KEY_QUEUED = "control_queued"
    const val KEY_QUEUED_AT = "control_queued_at"
    const val KEY_CONTROL_MESSAGE = "control_message"
    const val KEY_CONTROL_FAILED = "control_failed"
    /**
     * 当前展示相位对应的队列行 id。
     *
     * 没有它的时候，一条旧指令的迟到回执会把新指令刚写的“执行中”清掉：
     * 两个入口都只认 label，而 label 在“解锁/上锁/解锁”这种连续操作里完全相同。
     * 空/0 表示老数据或测试里的无 id 写入，按兼容路径处理。
     */
    const val KEY_ACTIVE_ID = "control_active_id"

    /** 当前乐观 effect 对应的队列行 id；旧 effect 不能覆盖新指令的 effect。 */
    const val KEY_EFFECT_ID = "control_effect_id"
    const val KEY_UNCERTAIN = "control_uncertain"
    const val KEY_UNCERTAIN_AT = "control_uncertain_at"
    const val KEY_VERIFY_LABEL = "control_verify_label"
    const val KEY_VERIFY_PHASE = "control_verify_phase"
    const val KEY_VERIFY_REASON = "control_verify_reason"
    const val KEY_VERIFY_SINCE = "control_verify_since"
    const val KEY_VERIFY_PENDING = "control_verify_pending"

    /** 旧版本使用的固定控制 key；只用于一次性迁移到当前 VIN 的槽位。 */
    val LEGACY_CONTROL_KEYS = listOf(
        KEY_PENDING,
        KEY_PENDING_AT,
        KEY_QUEUED,
        KEY_QUEUED_AT,
        KEY_UNCERTAIN,
        KEY_UNCERTAIN_AT,
        KEY_LAST_CONTROL_AT,
        KEY_CONTROL_MESSAGE,
        KEY_CONTROL_FAILED,
        KEY_VERIFY_LABEL,
        KEY_VERIFY_PHASE,
        KEY_VERIFY_REASON,
        KEY_VERIFY_SINCE,
        KEY_VERIFY_PENDING,
    )

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * 控制文案按 VIN 分槽。空 VIN 保留旧的无后缀 key，供没有车辆上下文的单测/旧数据使用。
     */
    fun controlKey(base: String, vin: String): String =
        if (vin.isBlank()) base else "$base@$vin"

    /**
     * 调用方没带 VIN 时（旧入口、测试、后台恢复）用当前快照 VIN 作为槽位。
     * 没有快照才落回旧的无后缀 key。
     */
    fun resolveControlVin(context: Context, vin: String): String {
        if (vin.isNotBlank()) return vin
        return prefs(context).getString(KEY_VIN, null)
            ?.trim()
            .orEmpty()
    }
}
