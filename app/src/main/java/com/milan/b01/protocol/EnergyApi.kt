package com.milan.b01.protocol

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject

/**
 * 能耗与历史：近 7 天里程、里程能耗明细、区间构成、周排行、充电历史与逐段行程。
 *
 * 这些接口都是只读的，允许在签名失败/host 404 时换一种方式重试；
 * 但每次重试都必须能解释"为什么可以重试"，避免把真正的业务错误盖成网络错误。
 */
internal class EnergyApi(private val core: AuthCore) {

    /**
     * 近 7 天里程（毫秒区间）。
     *
     * 与 [energyDetail] 是同一个接口，区别只在时间单位与业务参数名：
     * 这个接口用 `vin` + 毫秒 `begintime/endtime`，返回 `data.detail[]`（每天里程）与
     * `data.totalmileage`、`data.totalEnergy`、`data.deliveryDays`。
     *
     * 注意：`vin` 仍放在 GET query 里是当前服务端契约，客户端不能安全改成 POST；
     * 客户端自身不记录完整 URL，但代理/服务端访问日志仍可能留下 VIN，需服务端支持
     * POST 或日志脱敏后才能消除。这是已知风险，不要在本地日志里补打 URL。
     */
    fun recentMileageEnergy(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        beginTimeMs: Long,
        endTimeMs: Long,
    ): JSONObject {
        val params = linkedMapOf(
            "vin" to vin,
            "begintime" to beginTimeMs.toString(),
            "endtime" to endTimeMs.toString(),
        )
        var last: Exception? = null
        for (host in listOf(ProtocolConfig.DRIVING_RECORD_HOST, ProtocolConfig.GLOBAL_HOST).distinct()) {
            try {
                return core.oldGetJson(
                    host, ProtocolConfig.ENERGY_DETAIL_PATH, params,
                    old, gateway, deviceId, vin, carType, "energy_recent",
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
            }
        }
        throw last ?: ApiException("近 7 天里程请求失败", stage = "energy_recent")
    }

    /**
     * 里程能耗明细：累计能耗、总里程与每日里程。
     *
     * 业务参数用 `vin`（服务端按此名校验，换成 carvin 会被拒）。
     * 抓包显示这个接口**必须带 begintime/endtime**：只传 vin 时服务端会回 200 但只有一个空壳，
     * 综合能耗、总里程全都拿不到，所以带时间范围的组合排在前面。
     */
    fun energyDetail(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        beginTime: Long? = null,
        endTime: Long? = null,
    ): JSONObject {
        val hosts = listOf(ProtocolConfig.DRIVING_RECORD_HOST, ProtocolConfig.GLOBAL_HOST).distinct()
        val variants = buildList {
            if (beginTime != null && endTime != null) {
                add(
                    linkedMapOf(
                        "vin" to vin,
                        "begintime" to beginTime.toString(),
                        "endtime" to endTime.toString(),
                    ),
                )
            }
            add(linkedMapOf("vin" to vin))
        }
        var last: Exception? = null
        for (params in variants) {
            for (host in hosts) {
                try {
                    val json = core.oldGetJson(
                        host, ProtocolConfig.ENERGY_DETAIL_PATH, params,
                        old, gateway, deviceId, vin, carType, "energy_detail",
                    )
                    // 业务码非成功时换个组合再试，别把空壳当结果返回。
                    if (core.businessResult(json) !in setOf(null, "0", "200")) {
                        last = core.businessError("读取能耗明细", json, "energy_detail")
                        continue
                    }
                    return json
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    last = e
                }
            }
        }
        throw last ?: ApiException("能耗接口请求失败", stage = "energy_detail")
    }

    /** 区间能耗构成（行车/空调/其他）。该接口的业务参数名是 `carvin`。 */
    fun lastWeekEnergy(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        beginTime: Long,
        endTime: Long,
    ): JSONObject {
        val params = linkedMapOf(
            "begintime" to beginTime.toString(),
            "endtime" to endTime.toString(),
            "carvin" to vin,
        )
        return core.oldGetJson(
            ProtocolConfig.DRIVING_RECORD_HOST, ProtocolConfig.LAST_WEEK_ENERGY_PATH, params,
            old, gateway, deviceId, vin, carType, "energy_composition",
        )
    }

    /** 近 N 周百公里能耗排行。同为 `carvin` 业务参数。 */
    fun weeklyRank(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
    ): JSONObject = core.oldGetJson(
        ProtocolConfig.DRIVING_RECORD_HOST,
        ProtocolConfig.WEEKLY_RANK_PATH,
        linkedMapOf("carvin" to vin),
        old, gateway, deviceId, vin, carType, "energy_rank",
    )

    /**
     * 服务端充电历史（按日分页）。
     *
     * 契约来自零跑云端 `POST /carownerservice/charge/daily/detail/page`：
     * body 是 JSON（`vin/timeZone/startTime/endTime/pageNum/pageSize`），
     * **全部业务参数参与网关 HMAC-SHA256 签名**（`x-api-signature-version=2.0`）。
     *
     * 以前这里把业务参数交给旧链路 `md5Short + signStr`，签名输入里没有 body，
     * 服务端只看到 query 和 JSON，分页接口会直接拒绝。分页接口读操作，允许在
     * 网关签名失败时再试一次旧签名，兼容历史网关；任一成功即返回。
     */
    fun chargeHistory(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        startDate: String,
        endDate: String,
        timeZone: String,
        pageNum: Int,
        pageSize: Int,
        origin: String? = null,
    ): JSONObject = postPagedHistory(
        path = ProtocolConfig.CHARGE_HISTORY_PATH,
        stage = "charge_history",
        old = old,
        gateway = gateway,
        deviceId = deviceId,
        vin = vin,
        carType = carType,
        startTime = startDate,
        endTime = endDate,
        timeZone = timeZone,
        pageNum = pageNum,
        pageSize = pageSize,
        origin = origin,
    )

    /**
     * 分页历史统一请求（目前只用于充电历史）。
     *
     * 先按官方契约发“网关 HMAC 覆盖 body 参数”的请求；如果业务码拒绝，再发一次
     * 旧链路 `signStr` 请求。两者都是只读分页，重试不会产生副作用。host 只在
     * 404 / 未送达时回退，避免把真正的业务错误盖成网络错误。
     */
    private fun postPagedHistory(
        path: String,
        stage: String,
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        startTime: String,
        endTime: String,
        timeZone: String?,
        pageNum: Int,
        pageSize: Int,
        origin: String? = null,
    ): JSONObject {
        val params = linkedMapOf<String, String>("vin" to vin)
        if (timeZone != null) params["timeZone"] = timeZone
        params["startTime"] = startTime
        params["endTime"] = endTime
        params["pageNum"] = pageNum.toString()
        params["pageSize"] = pageSize.toString()
        val body = JSONObject().apply {
            put("vin", vin)
            if (timeZone != null) put("timeZone", timeZone)
            put("startTime", startTime)
            put("endTime", endTime)
            put("pageNum", pageNum.toString())
            put("pageSize", pageSize.toString())
        }
        // 新网关签名：body 参数也在 signBase 里；query 不再带 signStr。
        val v2Headers = LinkedHashMap<String, String>().apply {
            putAll(ProtocolConfig.appUserHeaders(deviceId, old.token))
            putAll(core.gatewayHeaders(params, deviceId, old.accountId, gateway.accessToken, gateway.signKey, vin, carType))
            put("Content-Type", "application/json; charset=utf-8")
        }
        // 旧网关兼容：签名元信息放 query，body 只放业务参数。
        val legacySigned = core.oldSignedParams(old, deviceId, params)
        val legacyHeaders = LinkedHashMap(core.controlHeaders(old, gateway, deviceId, vin, carType, legacySigned)).apply {
            put("Content-Type", "application/json; charset=utf-8")
        }
        // 官方 App 的历史分页跑在车辆路由返回的 appCenter 上；固定网关只在 appCenter
        // 缺失、非法或被服务端拒绝时兜底，避免把请求发到没有这辆车数据的分中心。
        // appCenter 是远端数据：非法值直接丢弃，绝不把 token/HMAC/VIN 发过去。
        val trustedOrigin = origin?.let { raw ->
            runCatching { MilanEndpoints.requireBaseUrl(raw, stage = stage) }.getOrNull()
        }
        val hosts = (listOfNotNull(trustedOrigin) +
            listOf(ProtocolConfig.DRIVING_RECORD_HOST, ProtocolConfig.GLOBAL_HOST)).distinct()
        var gatewayError: Exception? = null
        var legacyError: Exception? = null

        for (host in hosts) {
            try {
                return core.postJson(host + path, v2Headers, body, stage)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isAuthRejection(e)) throw e
                if (gatewayError == null) gatewayError = e
                if (!canTryNextHost(e, allowBusinessFallback = !origin.isNullOrBlank())) break
            }
        }

        for (host in hosts) {
            try {
                val url = (host + path).toHttpUrl().newBuilder()
                    .apply {
                        for (key in listOf("timespan", "nonce", "deviceID", "signStr")) {
                            legacySigned[key]?.let { addQueryParameter(key, it) }
                        }
                    }
                    .build()
                    .toString()
                return core.postJson(url, legacyHeaders, body, stage)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isAuthRejection(e)) throw e
                if (legacyError == null) legacyError = e
                if (!canTryNextHost(e, allowBusinessFallback = !origin.isNullOrBlank())) break
            }
        }

        val originLabel = origin?.takeIf { it.isNotBlank() }?.let { "host=${it.trimEnd('/')}；" }.orEmpty()
        val failure = gatewayError ?: legacyError
        if (failure is ApiException) {
            throw ApiException(
                message = originLabel + failure.message.orEmpty(),
                httpStatus = failure.httpStatus,
                stage = stage,
                notDelivered = failure.notDelivered,
                businessCode = failure.businessCode,
            )
        }
        throw ApiException(originLabel + "分页历史请求失败", stage = stage)
    }
}

private fun isAuthRejection(error: Exception): Boolean {
    val api = error as? ApiException ?: return false
    return api.httpStatus == 401 || api.httpStatus == 403 ||
        api.businessCode in setOf("401", "403")
}

private fun canTryNextHost(error: Exception, allowBusinessFallback: Boolean): Boolean {
    val api = error as? ApiException ?: return false
    if (api.httpStatus == 404) return true
    if (api.notDelivered && api.httpStatus == null) return true
    // appCenter 是官方分页主机；它若返回业务码，固定网关仍值得再试一次，
    // 因为分中心路由可能只对部分车辆可用。origin 为空时保持原行为。
    return allowBusinessFallback && api.businessCode != null
}
