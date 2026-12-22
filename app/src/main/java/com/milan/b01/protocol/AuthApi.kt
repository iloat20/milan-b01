package com.milan.b01.protocol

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
 * 零跑 App 登录链路的组装门面：短信验证码 → 旧 token → 新网关 accessToken/signKey。
 *
 * 本类只做**构造 + 端口出口**：不再逐条委托方法，方法签名与参数默认值都已迁到
 * [AuthSessionApi] / [VehicleApi] / [EnergyApi]，公共管道在 [AuthCore]。
 * 调用方按用途取端口：会话与登录走 [session]，车辆、车况与控车走 [vehicle]，
 * 能耗与历史走 [energy]。要改某个接口的行为，改对应的 Api 文件，不要往这里加逻辑。
 *
 * 挂起式：在 IO 上下文调用。协程取消会立刻断开在途 HTTP（`Call.cancel`），
 * 不再等读超时；协议细节以各 Api 与 [AuthCore] 的注释为准。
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

    internal val session: AuthSessionApi = AuthSessionApi(core, rsaPublicKey)
    internal val vehicle: VehicleApi = VehicleApi(core)
    internal val energy: EnergyApi = EnergyApi(core)

    data class RouteInfo(val appRegion: String, val appCenter: String)
}
