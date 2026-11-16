package com.milan.b01.protocol

/** 本地协议配置自检，便于启动时尽早暴露缺配。 */
object ProtocolKeys {
    fun describe(): String = buildString {
        append("APPVersion=").append(ProtocolConfig.appVersion)
        append(", RSA公钥长度=").append(ProtocolConfig.rsaPublicKey.length)
    }
}
