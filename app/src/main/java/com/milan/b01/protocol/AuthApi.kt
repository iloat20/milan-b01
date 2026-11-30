package com.milan.b01.protocol

import org.json.JSONObject

/**
 * 车况查询结果：信号表 + 服务端给的快照采集时间。
 *
 * [capturedAtMs] 可能为空（部分车型/网关不返回时间字段）。调用方必须把“没有服务端时间”
 * 和“有服务端时间但很旧”分开处理，不能拿请求完成时的本机墙钟冒充新鲜遥测。
 */
data class SignalQueryResult(
    val signals: Map<String, String>,
    val capturedAtMs: Long?,
)

/**
 * 零跑 App 登录链路：短信验证码 → 旧 token → 新网关 accessToken/signKey。
 *
 * 阻塞式，必须在后台线程调用。协议细节见 docs/superpowers/specs。
 *
 * 这个类只保留**公开 API 兼容**：方法签名与参数默认值一个都没变，内部按 endpoint
 * 拆到 [AuthSessionApi] / [VehicleApi] / [EnergyApi]，公共管道在 [AuthCore]。
 * 要改某个接口的行为，改对应的 Api 文件，不要往这里加逻辑。
 */
class AuthApi(
    transport: HttpTransport = HttpTransport(),
    appVersion: String = ProtocolConfig.appVersion,
    rsaPublicKey: String = ProtocolConfig.rsaPublicKey,
    subVersion: String = "3.24.5-1",
    /** 控车/查询专用短超时 transport；默认与 [transport] 相同，便于单测注入 mock。 */
    controlTransport: HttpTransport = transport,
) {
    private val core = AuthCore(transport, controlTransport, appVersion, subVersion)
    private val session = AuthSessionApi(core, rsaPublicKey)
    private val vehicle = VehicleApi(core)
    private val energy = EnergyApi(core)

    data class RouteInfo(val appRegion: String, val appCenter: String)

    // ------------------------------------------------------------ 旧链路

    fun sendSms(phone: String, deviceId: String): JSONObject = session.sendSms(phone, deviceId)

    /**
     * 短信验证码登录。
     *
     * @throws GeetestChallengeRequiredException 服务端要求极验验证时
     */
    fun login(
        phone: String,
        smsCode: String,
        deviceId: String,
        smDeviceId: String,
        captcha: GeetestResult? = null,
    ): OldAuth = session.login(phone, smsCode, deviceId, smDeviceId, captcha)

    // ------------------------------------------------------------ 新网关

    /** 用旧 token 换取新网关 accessToken/signKey。 */
    fun exchangeGateway(old: OldAuth, deviceId: String): GatewayAuth =
        session.exchangeGateway(old, deviceId)

    /** 网关 token 续期。 */
    fun refreshGateway(old: OldAuth, gateway: GatewayAuth, deviceId: String): GatewayAuth =
        session.refreshGateway(old, gateway, deviceId)

    /** 车辆列表（网关链路）。 */
    fun listVehicles(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String = "",
        carType: String = "",
    ): JSONObject = session.listVehicles(old, gateway, deviceId, vin, carType)

    // ------------------------------------------------------------ 车辆与车况

    /** 车辆所属区域路由；车况接口跑在 appRegion 这个主机下。 */
    fun getCarRoute(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
    ): RouteInfo = vehicle.getCarRoute(old, gateway, deviceId, vin, carType)

    /** 车况查询：返回信号表与服务端快照时间。 */
    fun querySignals(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        appRegion: String,
    ): SignalQueryResult = vehicle.querySignals(old, gateway, deviceId, vin, carType, appRegion)

    /** 驻车环视照片信息（`data.fileUrl` + `data.uploadTime`）；拿不到返回 null。 */
    fun parkingPhoto(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        appRegion: String,
    ): JSONObject? = vehicle.parkingPhoto(old, gateway, deviceId, vin, carType, appRegion)

    // ------------------------------------------------------------ 控车

    /** 下发控车指令，返回服务端 msgID（可能为空字符串）。 */
    fun sendControl(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        appRegion: String,
        command: ControlCommand,
        opPassword: String,
    ): String = vehicle.sendControl(old, gateway, deviceId, vin, carType, appRegion, command, opPassword)

    /**
     * 查询控车结果。
     *
     * 判定依据来自 leapauto：响应顶层 `result == "0"` 表示车辆已执行；
     * 执行后的具体状态文案取顶层 `state`，回退 `status`。
     * 未确认时 confirmed=false，调用方继续轮询。
     */
    fun queryControlResult(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        appRegion: String,
        msgId: String,
    ): RemoteControlResult? = vehicle.queryControlResult(old, gateway, deviceId, vin, carType, appRegion, msgId)

    // ------------------------------------------------------------ 能耗与历史

    /**
     * 近 7 天里程（毫秒区间）。
     *
     * 与 [energyDetail] 是同一个接口，区别只在时间单位与业务参数名：
     * 这个接口用 `vin` + 毫秒 `begintime/endtime`，返回 `data.detail[]`（每天里程）与
     * `data.totalmileage`、`data.totalEnergy`、`data.deliveryDays`。
     */
    fun recentMileageEnergy(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        beginTimeMs: Long,
        endTimeMs: Long,
    ): JSONObject = energy.recentMileageEnergy(old, gateway, deviceId, vin, carType, beginTimeMs, endTimeMs)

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
    ): JSONObject = energy.energyDetail(old, gateway, deviceId, vin, carType, beginTime, endTime)

    /** 区间能耗构成（行车/空调/其他）。该接口的业务参数名是 `carvin`。 */
    fun lastWeekEnergy(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
        beginTime: Long,
        endTime: Long,
    ): JSONObject = energy.lastWeekEnergy(old, gateway, deviceId, vin, carType, beginTime, endTime)

    /** 近 N 周百公里能耗排行。同为 `carvin` 业务参数。 */
    fun weeklyRank(
        old: OldAuth,
        gateway: GatewayAuth,
        deviceId: String,
        vin: String,
        carType: String,
    ): JSONObject = energy.weeklyRank(old, gateway, deviceId, vin, carType)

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
    ): JSONObject = energy.chargeHistory(
        old, gateway, deviceId, vin, carType,
        startDate, endDate, timeZone, pageNum, pageSize, origin,
    )
}
