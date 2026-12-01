package com.milan.b01.protocol

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 全局唯一的 OkHttpClient。
 *
 * 之前每个 [AuthApi] 实例各建一个 client，导致首页、数据页、每次后台 Worker 都各有一套
 * 连接池与线程池：连接复用与 TLS 会话复用全部丢失，请求要多一次握手，线程与内存也翻倍。
 *
 * `retryOnConnectionFailure(false)`：控车接口不是幂等操作，"连接复用过程中悄悄重发"
 * 在业务层是不可接受的，重发只由 [VehicleRepository] 按 `notDelivered` 显式决定。
 *
 * `followRedirects/followSslRedirects = false`：自定义鉴权头与签名不能跟着 3xx 漂到另一台
 * 主机；服务端确实需要跳转时，由调用方按新地址重新签名，而不是让 OkHttp 自动转发。
 */
object MilanHttp {

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            // 3xx 不自动跟随：默认会把 token/HMAC 头原样带到重定向目标。
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    /**
     * 只读资源专用 client：静态地图等无副作用的 GET 允许 OkHttp 在连接层失败时
     * 换一条连接重试。池里的连接被服务端/网络设备提前回收时，下一次打开位置卡
     * 不必等到用户手动重试；控车、登录与会话续期仍走关闭自动重试的
     * [client]/[controlClient]，避免非幂等请求被重放。
     *
     * 与 [client] 共享连接池/Dispatcher，不额外占用线程或 socket。
     */
    val readClient: OkHttpClient by lazy {
        client.newBuilder()
            .retryOnConnectionFailure(true)
            .build()
    }

    /**
     * 控车链路专用 client：单次请求必须短，才能让轮询总时长可控。
     *
     * 与 [client] 共享连接池/Dispatcher；只覆盖超时，不改变连接复用。
     */
    val controlClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }
}
