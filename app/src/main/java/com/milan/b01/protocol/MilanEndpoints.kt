package com.milan.b01.protocol

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 服务端返回主机的唯一边界。
 *
 * `getCarRoute` 的 `appRegion/appCenter` 是**远端数据**，不能直接当请求基址：它们会决定
 * `token`、网关 HMAC、旧链路 `XFX-CDN-CROSS-NODE` 和 VIN 发往哪台主机。这里只接受
 * 零跑官方根域及其子域，并且只接受“纯 origin”（无端口、无路径、无 query/fragment）。
 *
 * 这说明是白名单而不是“看起来像 URL”：
 * - `https://appregion.leapmotor.com.evil.example` 不是官方子域；
 * - `https://appregion.leapmotor.com@evil.example` 的 host 是 evil.example；
 * - `http://appregion.leapmotor.com`、`:8443`、`/path`、`?x=y` 全部拒绝。
 *
 * 证书 pinning 是另一层控制，需要与 OEM 的证书轮换/备份 pin 方案一起上线；本类不伪造 pin。
 */
internal object MilanEndpoints {

    /**
     * 只允许官方根域，以及服务端确实会返回/客户端实际使用的官方主机。
     * 旧实现接受任意 `*.leapmotor.com` 子域；一旦某个子域被第三方接管/配置错误，
     * token、VIN 和控车签名都会被发到非预期主机。
     *
     * 国内路由实际使用：`appRegion=vehicle.leapmotor.com`，`appCenter=appgateway.leapmotor.com`。
     * P2-3 曾只保留 appregion/appcenter 前缀，导致车况刷新被自己的白名单拒绝；这里把实际
     * 主机显式补回，仍拒绝任意未知子域。
     */
    private val TRUSTED_HOSTS = listOf(
        Regex("^(leapmotor\\.com|leapmotor\\.cn)$"),
        Regex("^(appregion|appcenter|app-center)(-[a-z0-9]+)?\\.leapmotor\\.(com|cn)$"),
        // 国内实际路由：appRegion=vehicle，appCenter=appgateway；固定网关/登录/隐私也在这里显式列出。
        // 不再用“任意 *.leapmotor.com”兜底，新增主机必须逐条审查后加入。
        Regex("^(vehicle|appgateway|app-gw-global-master|appuser|apptec)\\.leapmotor\\.(com|cn)$"),
    )

    /**
     * 校验并规范化一个服务端返回的基址。
     *
     * 返回值不带末尾 `/`，调用方仍按 `base + path` 拼接；这样不会把 `%2F` 之类的
     * 编码路径带进后续请求。
     */
    fun requireBaseUrl(raw: String, stage: String): String {
        val candidate = raw.trim()
        val url = candidate.toHttpUrlOrNull()
            ?: throw rejected(stage, "不是合法 URL")
        if (!url.isHttps) throw rejected(stage, "不是 HTTPS")
        if (url.port != 443) throw rejected(stage, "使用了非 443 端口")
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) {
            throw rejected(stage, "包含 URL 用户信息")
        }
        // appRegion/appCenter 是 origin 级别的值；带路径或 query 的值可能被用来改变后续
        // 请求的语义，直接拒绝而不是“尽量兼容”。
        if (url.encodedPath != "/" || url.query != null || url.fragment != null) {
            throw rejected(stage, "包含路径、query 或 fragment")
        }
        if (!isTrustedHost(url.host)) throw rejected(stage, "不是零跑官方域名")
        return url.newBuilder()
            .encodedPath("/")
            .query(null)
            .fragment(null)
            .build()
            .toString()
            .trimEnd('/')
    }

    /** 只做主机名判断，供测试和诊断使用；输入为空按不可信处理。 */
    fun isTrustedHost(host: String): Boolean {
        val normalized = host.trim().lowercase().trimEnd('.')
        if (normalized.isEmpty()) return false
        return TRUSTED_HOSTS.any { it.matches(normalized) }
    }

    private fun rejected(stage: String, reason: String) =
        ApiException("服务端返回的地址被拒绝（$stage）：$reason", stage = stage)
}
