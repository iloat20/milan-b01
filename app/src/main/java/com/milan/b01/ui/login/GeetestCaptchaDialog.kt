package com.milan.b01.ui.login

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.milan.b01.BuildConfig
import com.milan.b01.protocol.GeetestChallenge
import com.milan.b01.protocol.GeetestResult
import org.json.JSONObject
import com.milan.b01.ui.theme.MilanSurface
import com.milan.b01.util.ignoreFailure
import kotlinx.coroutines.delay
import com.milan.b01.ui.theme.MilanText
import com.milan.b01.ui.theme.MilanDangerText
import com.milan.b01.ui.theme.MilanMuted

private val Muted = MilanMuted
private val Accent = MilanText
private val Warn = MilanDangerText

/**
 * 极验 GT4 安全验证弹窗。
 *
 * 用原生 WebView 加载极验轻量 JS（gt4.js），不引入第三方 AAR；滑块结果通过
 * `AndroidBridge.onSuccess` 回传，转成 [GeetestResult] 后由登录流程带参重试。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GeetestCaptchaDialog(
    challenge: GeetestChallenge,
    onSuccess: (GeetestResult) -> Unit,
    onDismiss: () -> Unit,
    onError: (String) -> Unit = {},
) {
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }

    LaunchedEffect(reloadKey) {
        loading = true
        error = null
        delay(9_000L)
        if (loading) {
            error = "安全验证加载超时，可能是网络受限或服务端未开放，请稍后重试"
            loading = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            backgroundBlurRadius = 24.dp,
            windowShape = RoundedCornerShape(22.dp),
        ),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .padding(vertical = 24.dp),
            shape = RoundedCornerShape(22.dp),
            color = MilanSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("安全验证", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Spacer()
                        Text("拖动滑块完成拼图后会自动继续登录", style = MaterialTheme.typography.labelSmall, color = Muted)
                    }
                    TextButton(onClick = onDismiss) { Text("关闭", color = Muted) }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(310.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (error != null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(error ?: "加载失败", style = MaterialTheme.typography.labelSmall, color = Warn)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                OutlinedButton(onClick = onDismiss) { Text("关闭", color = Muted) }
                                Button(onClick = { reloadKey++ }) { Text("重试加载") }
                            }
                        }
                    } else {
                        if (loading) {
                            LoadingIndicator(Modifier.size(32.dp), color = Accent)
                        }
                        GeetestWebView(
                            reloadKey = reloadKey,
                            challenge = challenge,
                            onReady = { loading = false },
                            onSuccess = onSuccess,
                            onError = { message ->
                                loading = false
                                error = message
                                onError(message)
                            },
                            onClose = onDismiss,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Spacer() = androidx.compose.foundation.layout.Spacer(Modifier.height(2.dp))

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
private fun GeetestWebView(
    reloadKey: Int,
    challenge: GeetestChallenge,
    onReady: () -> Unit,
    onSuccess: (GeetestResult) -> Unit,
    onError: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bridge = remember(reloadKey) {
        GeetestBridge(challenge.requestId, onReady, onSuccess, onError, onClose)
    }
    val html = remember(reloadKey, challenge.captchaId, challenge.riskType) {
        buildGeetestHtml(challenge.captchaId, challenge.riskType)
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(AndroidColor.TRANSPARENT)
                // 极验不需要第三方 Cookie；页面挂着 JS 桥，能少一点都不留。
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                    // 之前是 ALWAYS_ALLOW：https 页面可加载 http 资源，中间人就能往一个挂着
                    // AndroidBridge 的页面里注入脚本。验证码本身走 https，收紧为 NEVER_ALLOW。
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    allowFileAccess = false
                    allowContentAccess = false
                    setGeolocationEnabled(false)
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                        // 只在 debug 包里转述验证码页面自己的 console 输出：内容不可控
                        // （可能带 challenge/token），release 没有剥离 Log.d，不能照原样落到 logcat。
                        if (BuildConfig.DEBUG) {
                            Log.d(
                                "GeetestCaptcha",
                                "${consoleMessage?.message()} -- line ${consoleMessage?.lineNumber()}",
                            )
                        }
                        return true
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                        Log.e("GeetestCaptcha", "Resource error: ${error?.description} for ${request?.url}")
                    }

                    /** 只允许 https 跳转：挡住 file:/content:/intent: 等本地协议被页面拉起。 */
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean = request?.url?.scheme != "https"
                }
                addJavascriptInterface(bridge, "AndroidBridge")
                loadDataWithBaseURL("https://appuser.leapmotor.cn", html, "text/html", "UTF-8", null)
            }
        },
        onRelease = { webView ->
            // Dialog 关闭后必须销毁 WebView，否则每次风控登录都会泄漏一个实例。
            ignoreFailure {
                webView.stopLoading()
                webView.removeJavascriptInterface("AndroidBridge")
                webView.loadUrl("about:blank")
                webView.destroy()
            }
        },
    )
}

private class GeetestBridge(
    private val requestId: String,
    private val onReady: () -> Unit,
    private val onSuccess: (GeetestResult) -> Unit,
    private val onError: (String) -> Unit,
    private val onClose: () -> Unit,
) {
    // @JavascriptInterface 默认在 WebView 的 JavaBridge 线程回调，不是主线程。
    // Compose 的 MutableState 只能在主线程写；之前 onReady/onError 直接从桥线程改
    // loading/error，可能抛 snapshot 线程检查或让 UI 闪一下回旧值。
    private val mainHandler = Handler(Looper.getMainLooper())

    // JS 可能连续回调 success/error；只让第一个终态回调生效，避免重复提交登录。
    private val completed = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun onMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action()
        } else {
            mainHandler.post(action)
        }
    }

    @JavascriptInterface
    fun onReady(): Unit = onMain { onReady.invoke() }

    @JavascriptInterface
    fun onSuccess(resultJson: String) {
        if (!completed.compareAndSet(false, true)) return
        val result = try {
            GeetestResult.fromValidateJson(resultJson, requestId)
        } catch (e: Exception) {
            // 解析失败不是“成功终态”：允许用户在验证码里重试。
            completed.set(false)
            onMain { onError.invoke("解析验证结果失败：${e.message}") }
            return
        }
        onMain { onSuccess.invoke(result) }
    }

    @JavascriptInterface
    fun onError(errorJson: String) {
        if (!completed.compareAndSet(false, true)) return
        onMain { onError.invoke(errorJson) }
    }

    @JavascriptInterface
    fun onClose(): Unit = onMain { onClose.invoke() }
}

private fun buildGeetestHtml(captchaId: String, riskType: String): String {
    val cleanRiskType = riskType.trim()
    // 服务端返回的 riskType 之前直接拼进 JS 字符串，含引号就能跳出赋值语句。
    // 统一走 JSON 字符串转义（org.json 的 quote），页面脚本拿到的一定是合法字面量。
    val riskAssignment = if (cleanRiskType.isNotEmpty()) {
        val quoted = JSONObject.quote(cleanRiskType)
        "config.riskType = $quoted; config.risk_type = $quoted;"
    } else ""
    val quotedCaptchaId = JSONObject.quote(captchaId.trim())

    return """
        <!DOCTYPE html>
        <html>
        <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
            <title>安全验证</title>
            <script>
                window.onerror = function(msg, url, line) {
                    window.AndroidBridge && window.AndroidBridge.onError("脚本错误: " + msg + " (行" + line + ")");
                };
            </script>
            <script src="https://static.geetest.com/v4/gt4.js"></script>
            <style>
                html, body {
                    margin: 0; padding: 0; width: 100%; height: 100%;
                    background-color: transparent;
                    display: flex; justify-content: center; align-items: center;
                    overflow: hidden;
                    font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                }
                #captcha { width: 100%; display: flex; justify-content: center; align-items: center; }
            </style>
        </head>
        <body>
            <div id="captcha"></div>
            <script>
                function startGeetest() {
                    if (typeof initGeetest4 !== 'function') {
                        window.AndroidBridge && window.AndroidBridge.onError("极验脚本未能下载，请检查网络");
                        return;
                    }
                    var config = {
                        captchaId: $quotedCaptchaId,
                        product: "float",
                        language: "zho",
                        protocol: "https://",
                        timeout: 8000
                    };
                    $riskAssignment
                    initGeetest4(config, function (captchaObj) {
                        window.captchaObj = captchaObj;
                        captchaObj.appendTo("#captcha");
                        captchaObj.onReady(function () {
                            window.AndroidBridge && window.AndroidBridge.onReady();
                            try {
                                if (typeof captchaObj.showBox === 'function') {
                                    captchaObj.showBox();
                                } else if (typeof captchaObj.showCaptcha === 'function') {
                                    captchaObj.showCaptcha();
                                }
                            } catch(e) {}
                        });
                        captchaObj.onSuccess(function () {
                            var result = captchaObj.getValidate();
                            if (result) {
                                window.AndroidBridge && window.AndroidBridge.onSuccess(JSON.stringify(result));
                            }
                        });
                        captchaObj.onError(function (error) {
                            var errStr = "";
                            try { errStr = JSON.stringify(error || {}); } catch(e) { errStr = String(error); }
                            window.AndroidBridge && window.AndroidBridge.onError("验证码服务提示: " + errStr);
                        });
                        captchaObj.onClose(function () {
                            window.AndroidBridge && window.AndroidBridge.onClose();
                        });
                    });
                }

                if (document.readyState === 'complete' || document.readyState === 'interactive') {
                    startGeetest();
                } else {
                    window.addEventListener('DOMContentLoaded', startGeetest);
                }
            </script>
        </body>
        </html>
    """.trimIndent()
}
