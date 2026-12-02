package com.milan.b01.data

import com.milan.b01.protocol.ApiException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 控车失败的归因类型。
 *
 * 不同失败给用户的下一步动作完全不同：网络没发出去可以重试；车辆条件不满足重试也没用；
 * 已发出但没响应则**不能**重试（可能是第二次下发）。把这些折叠成一句"操作失败"，
 * 用户只能靠猜。
 */
enum class ControlFailureKind(
    /** 是否适合让用户直接重试。 */
    val retryable: Boolean,
    /** 是否需要重新输入操作密码。 */
    val needsPassword: Boolean = false,
) {
    /** 连接未建立/网络不可用，确定没有下发。 */
    NOT_DELIVERED(true),

    /** 平台收下了，但车辆休眠/离线，没有执行。 */
    VEHICLE_ASLEEP(true),

    /** 登录态失效或未登录。 */
    AUTH_EXPIRED(false),

    /** 本地没有操作密码。 */
    PASSWORD_REQUIRED(true, needsPassword = true),

    /** 操作密码错误。 */
    PASSWORD_INVALID(true, needsPassword = true),

    /** 平台限流/操作过于频繁。 */
    RATE_LIMITED(true),

    /** 平台拒绝了请求参数（通常不是车辆状态问题）。 */
    REQUEST_REJECTED(false),

    /** 车辆明确拒绝执行（电量、充电枪、防夹等条件不满足）。 */
    VEHICLE_REJECTED(false),

    /** 执行过程中被车辆状态变化或并发操作打断。 */
    INTERRUPTED(true),

    /** 已经发出，但没拿到平台响应；不能当作"没发出去"。 */
    DELIVERY_UNKNOWN(false),

    /** 未归因。 */
    UNKNOWN(true),
}

/** 一条可归因、可行动的控车失败。 */
data class ControlFailure(
    val kind: ControlFailureKind,
    /** 直接展示给用户的文案，带下一步动作。 */
    val userMessage: String,
    /** 原始技术信息，只用于排查，不直接铺在界面上。 */
    val detail: String? = null,
    val retryable: Boolean = kind.retryable,
    val needsPassword: Boolean = kind.needsPassword,
) {
    companion object {
        /** 发送前就耗尽预算：请求没有产生，按“确定没下发”处理，允许用户直接重试。 */
        fun notDeliveredTimeout(label: String) = ControlFailure(
            kind = ControlFailureKind.NOT_DELIVERED,
            userMessage = "「$label」尚未发出：等待发送超时，请检查网络后重试。",
            detail = "control timeout before send",
        )
    }
}

/**
 * 把原始异常收敛成 [ControlFailure]。
 *
 * 判据顺序是有意的：先看"有没有发出去"（`notDelivered`），再看鉴权，最后才看业务文案。
 * 只有服务端明确返回业务码时，才允许把失败归因为"车辆拒绝"；读超时/解析失败这类
 * 没有业务码的控制阶段异常，必须落到 [ControlFailureKind.DELIVERY_UNKNOWN]，
 * 否则会把"可能已经下发"错报成"失败"，诱导用户再点一次。
 */
object ControlFailureClassifier {

    fun classify(error: Throwable, label: String): ControlFailure {
        if (error is ApiException) return classifyApi(error, label)
        val detail = error.message.orEmpty().take(160)
        return when (error) {
            is UnknownHostException, is ConnectException ->
                failure(
                    ControlFailureKind.NOT_DELIVERED,
                    "网络不可用，「$label」没有发出。检查网络后重试。",
                    detail,
                )

            is SocketTimeoutException ->
                failure(
                    ControlFailureKind.DELIVERY_UNKNOWN,
                    "「$label」可能已发出，但没收到平台响应。请勿重复操作，等待车况确认。",
                    detail,
                )

            is IOException ->
                // 这里只拿到一个笼统的 IOException：可能在建连时失败，也可能读响应时断开，
                // 不能像 UnknownHost/ConnectException 那样断言“没发出去”。保守落“可能已发出”，
                // 让队列等遥测裁决，而不是诱导用户重试。
                failure(
                    ControlFailureKind.DELIVERY_UNKNOWN,
                    "「$label」可能已发出，但网络中断导致没收到完整响应。请勿重复操作，等待车况确认。",
                    detail,
                )

            else -> failure(
                ControlFailureKind.UNKNOWN,
                "「$label」失败：${detail.ifBlank { "未知原因" }}。请稍后重试。",
                detail,
            )
        }
    }

    private fun classifyApi(error: ApiException, label: String): ControlFailure {
        val raw = error.message.orEmpty()
        val detail = raw.take(160)
        val lower = raw.lowercase()

        // 1. 请求根本没到服务端：可以安全重试。
        if (error.notDelivered) {
            return failure(
                ControlFailureKind.NOT_DELIVERED,
                "网络不可用，「$label」没有发出。检查网络后重试。",
                detail,
            )
        }

        // 2. 鉴权：刷新也救不回来时，只有重新登录。
        if (error.httpStatus == 401 || error.httpStatus == 403 ||
            error.stage == "session" || error.stage == "gateway_refresh" || error.stage == "gateway_login"
        ) {
            return failure(
                ControlFailureKind.AUTH_EXPIRED,
                "登录已失效，请重新登录后再操作。",
                detail,
            )
        }

        // 3. 本地/服务端对操作密码的明确反馈。
        if (containsAny(lower, PASSWORD_REQUIRED_PATTERNS)) {
            return failure(
                ControlFailureKind.PASSWORD_REQUIRED,
                "需要先设置操作密码，才能下发「$label」。",
                detail,
            )
        }
        if (containsAny(lower, PASSWORD_INVALID_PATTERNS)) {
            return failure(
                ControlFailureKind.PASSWORD_INVALID,
                "操作密码不正确，请重新输入后再试。",
                detail,
            )
        }

        // 4. 平台限流：等一会儿，不是车辆问题。
        if (containsAny(lower, RATE_LIMITED_PATTERNS)) {
            return failure(
                ControlFailureKind.RATE_LIMITED,
                "操作过于频繁，平台暂时拒绝。请稍后再试。",
                detail,
            )
        }

        // 5. 平台受理了，但车辆休眠/离线。
        if (containsAny(lower, VEHICLE_ASLEEP_PATTERNS)) {
            return failure(
                ControlFailureKind.VEHICLE_ASLEEP,
                "车辆可能休眠或离线，「$label」没有送达。请稍后重试，或先解锁车辆唤醒。",
                detail,
            )
        }

        // 6. 执行中被车辆状态变化/并发操作打断。
        if (containsAny(lower, INTERRUPTED_PATTERNS)) {
            return failure(
                ControlFailureKind.INTERRUPTED,
                "「$label」执行中被车辆状态变化打断。请刷新车况后重试。",
                detail,
            )
        }

        // 7. 只有服务端明确给了业务码，才归因为"请求/车辆拒绝"。
        if (error.businessCode != null) {
            val reason = serverReason(raw)
            return if (error.businessCode == "1" || raw.contains("参数")) {
                failure(
                    ControlFailureKind.REQUEST_REJECTED,
                    "平台拒绝了这次请求（$reason）。请检查参数与操作密码后再试。",
                    detail,
                )
            } else {
                failure(
                    ControlFailureKind.VEHICLE_REJECTED,
                    "车辆当前状态不允许「$label」：$reason。请先调整车辆状态再试。",
                    detail,
                )
            }
        }

        // 8. 控制阶段没有业务码：请求可能已经送达，不能报"失败"。
        if (error.stage == "control") {
            return failure(
                ControlFailureKind.DELIVERY_UNKNOWN,
                "「$label」可能已发出，但没收到平台响应。请勿重复操作，等待车况确认。",
                detail,
            )
        }

        return failure(
            ControlFailureKind.UNKNOWN,
            "「$label」失败：${detail.ifBlank { "未知原因" }}。请稍后重试。",
            detail,
        )
    }

    private fun failure(kind: ControlFailureKind, message: String, detail: String?) =
        ControlFailure(kind = kind, userMessage = message, detail = detail)

    private fun containsAny(text: String, patterns: List<String>): Boolean =
        patterns.any { text.contains(it) }

    /** 从 `上锁失败(2): 车辆已休眠` 里取服务端那半句，截断避免把整段协议串铺到界面。 */
    private fun serverReason(raw: String): String {
        val colon = maxOf(raw.lastIndexOf(':'), raw.lastIndexOf('：'))
        val reason = if (colon >= 0) raw.substring(colon + 1) else raw
        return reason.trim().take(80).ifBlank { "车辆未接受这次操作" }
    }

    private val PASSWORD_REQUIRED_PATTERNS = listOf("需要操作密码", "请先设置", "未设置操作密码")

    private val PASSWORD_INVALID_PATTERNS =
        listOf("操作密码错误", "操作密码不正确", "操作密码无效", "密码错误", "密码不正确", "密码校验", "oppwd")

    private val RATE_LIMITED_PATTERNS = listOf("频繁", "限流", "操作过快", "冷却中")

    private val VEHICLE_ASLEEP_PATTERNS =
        listOf("休眠", "离线", "未唤醒", "车辆无响应", "车辆未响应", "车辆响应超时")

    private val INTERRUPTED_PATTERNS =
        listOf("状态变化", "状态已变", "正在执行", "操作冲突", "请勿重复", "并发")
}
