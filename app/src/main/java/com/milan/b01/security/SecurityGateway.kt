package com.milan.b01.security

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 设备安全端口：业务层只要求“给我一个可信设备标识”，不感知数美类名、dex 加载和回调桥。
 *
 * 这不是为了抽象而抽象：登录仓储可以注入假实现做 JVM 测试，数美 SDK 也只剩
 * [ShumeiSecurityGateway] 一个出口。
 */
interface SecurityGateway {
    suspend fun deviceFingerprint(): String
}

/**
 * 数美实现。初始化与取指纹都在 IO 线程；SDK 本身是阻塞/回调式，不能占用主线程。
 *
 * `initialize` 失败时不在这里吞掉：`requireDeviceId` 会抛出带 [DeviceSecurityFailure]
 * 的异常，由登录仓储统一映射成用户文案。
 */
class ShumeiSecurityGateway(private val context: Context) : SecurityGateway {
    override suspend fun deviceFingerprint(): String = withContext(Dispatchers.IO) {
        ShumeiSecurityManager.initialize(context.applicationContext)
        ShumeiSecurityManager.requireDeviceId()
    }
}
