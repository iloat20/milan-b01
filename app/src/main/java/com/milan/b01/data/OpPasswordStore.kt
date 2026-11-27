package com.milan.b01.data

import android.annotation.SuppressLint
import android.content.Context
import androidx.core.content.edit
import com.milan.b01.security.KeystoreCipher
import com.milan.b01.security.StringCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 控车操作密码的本地留存。
 *
 * 服务端要求每条控车指令带 `oppwd`（AES 加密后的操作密码），而磁贴/小组件在后台下发指令时
 * 没法弹窗，所以密码必须在本地留一份。只在 SharedPreferences 里存密文：明文用 Android
 * Keystore 中不可导出的 AES-256-GCM 密钥加密（见 [KeystoreCipher]）。
 * Keystore 密钥不参与备份/换机迁移，读不出来时按"未设置"处理，重新输入即可。
 */
class OpPasswordStore(
    context: Context,
    private val cipher: StringCipher = KeystoreCipher(KEY_ALIAS),
) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * 已保存的操作密码；未设置或解密失败返回 null。
     *
     * **不做实例缓存**：这个类会被 `AppUseCases`、`ProfileScreen`、`LogoutUseCase`、
     * `ControlWorker` 分别构造。按实例缓存会让“我的”页设置/清除后，首页单例仍读旧值，
     * 清除密码后旧密码还留在内存里。每次在 IO 上读一次密文并解密，成本远低于一次控车。
     */
    suspend fun get(): String? = withContext(Dispatchers.IO) {
        runCatching {
            prefs.getString(KEY_CIPHER, null)?.let(cipher::decrypt)
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    suspend fun save(password: String) {
        val clean = password.trim()
        require(clean.isNotBlank()) { "操作密码不能为空" }
        withContext(Dispatchers.IO) {
            val stored = cipher.encrypt(clean)
            // 同步落盘（commit）：调用方拿到返回就已持久化，随后可能立刻由 Worker 读用。
            prefs.edit(commit = true) { putString(KEY_CIPHER, stored) }
            check(prefs.getString(KEY_CIPHER, null) == stored) { "操作密码保存失败" }
        }
    }

    // 必须拿 commit() 的布尔结果判断是否落盘；KTX 的 edit(commit = true) 会丢掉这个结果。
    @SuppressLint("UseKtx")
    suspend fun clear() = withContext(Dispatchers.IO) {
        // 这里必须检查 commit() 的返回值：登出时若清除失败，旧密码会留给下一次登录后的
        // 后台控车使用。`edit(commit = true)` 只提交、不返回结果，失败会被静默吞掉。
        check(prefs.edit().remove(KEY_CIPHER).commit()) { "清除操作密码失败" }
    }

    private companion object {
        const val PREFS_NAME = "milan_secure"
        const val KEY_CIPHER = "op_password"
        const val KEY_ALIAS = "milan_op_password"
    }
}
