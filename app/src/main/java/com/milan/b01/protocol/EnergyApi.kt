package com.milan.b01.protocol

import org.json.JSONObject

/**
 * 能耗与历史：近 7 天里程、里程能耗明细、区间构成与周排行。
 *
 * 这些接口都是只读的；充电历史与逐段行程已随全屏数据页删除。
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
    suspend fun recentMileageEnergy(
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
        // 只走已验证的旧业务网关 appgateway。GLOBAL_HOST 上没有 /carownerservice 路由
        // （实测恒返回 404 Route Not Found），回退过去只会把 appgateway 的真实业务/鉴权错误盖成 HTTP 404。
        return core.oldGetJson(
            ProtocolConfig.DRIVING_RECORD_HOST, ProtocolConfig.ENERGY_DETAIL_PATH, params,
            old, gateway, deviceId, vin, carType, "energy_recent",
        )
    }

    /**
     * 里程能耗明细：累计能耗、总里程与每日里程。
     *
     * 业务参数用 `vin`（服务端按此名校验，换成 carvin 会被拒）。
     * 抓包显示这个接口**必须带 begintime/endtime**：只传 vin 时服务端会回 200 但只有一个空壳，
     * 综合能耗、总里程全都拿不到，所以带时间范围的组合排在前面。
     */
    suspend fun energyDetail(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        beginTime: Long? = null,
        endTime: Long? = null,
    ): JSONObject {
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
        var firstError: Exception? = null
        var lastError: Exception? = null
        for (params in variants) {
            try {
                val json = core.oldGetJson(
                    ProtocolConfig.DRIVING_RECORD_HOST, ProtocolConfig.ENERGY_DETAIL_PATH, params,
                    old, gateway, deviceId, vin, carType, "energy_detail",
                )
                // 业务码非成功时换个组合再试，别把空壳当结果返回。
                if (core.businessResult(json) !in setOf(null, "0", "200")) {
                    val error = core.businessError("读取能耗明细", json, "energy_detail")
                    if (firstError == null) firstError = error
                    lastError = error
                    continue
                }
                return json
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (firstError == null) firstError = e
                lastError = e
            }
        }
        // 主契约是带时间范围的第一个组合：保留它的真实错误，不被兜底组合（如仅 vin 的 404）覆盖。
        throw firstError ?: lastError ?: ApiException("能耗接口请求失败", stage = "energy_detail")
    }

    /** 区间能耗构成（行车/空调/其他）。该接口的业务参数名是 `carvin`。 */
    suspend fun lastWeekEnergy(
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
    suspend fun weeklyRank(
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
}
