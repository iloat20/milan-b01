package com.milan.b01.ui.login

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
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
import androidx.compose.material3.CircularProgressIndicator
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
import com.milan.b01.protocol.GeetestChallenge
import com.milan.b01.protocol.GeetestResult
import com.milan.b01.ui.theme.MilanSurface
import kotlinx.coroutines.delay

private val Muted = Color(0xFF8A8F98)
private val Faint = Color(0xFF6C727C)
private val Accent = Color(0xFF4C8DFF)
private val Warn = Color(0xFFFF9AA2)

/**
 * 极验 GT4 安全验证弹窗。
 *
 * 用原生 WebView 加载极验轻量 JS（gt4.js），不引入第三方 AAR；滑块结果通过
 * `AndroidBridge.onSuccess` 回传，转成 [GeetestResult] 后由登录流程带参重试。
 */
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
                            CircularProgressIndicator(Modifier.size(32.dp), color = Accent, strokeWidth = 2.5.dp)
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

@SuppressLint("SetJavaScriptEnabled")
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
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                        Log.d("GeetestCaptcha", "${consoleMessage?.message()} -- line ${consoleMessage?.lineNumber()}")
                        return true
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                        Log.e("GeetestCaptcha", "Resource error: ${error?.description} for ${request?.url}")
                    }
                }
                addJavascriptInterface(bridge, "AndroidBridge")
                loadDataWithBaseURL("https://appuser.leapmotor.cn", html, "text/html", "UTF-8", null)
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
    @JavascriptInterface
    fun onReady(): Unit {
        onReady.invoke()
    }

    @JavascriptInterface
    fun onSuccess(resultJson: String): Unit {
        try {
            onSuccess.invoke(GeetestResult.fromValidateJson(resultJson, requestId))
        } catch (e: Exception) {
            onError.invoke("解析验证结果失败：${e.message}")
        }
    }

    @JavascriptInterface
    fun onError(errorJson: String): Unit {
        onError.invoke(errorJson)
    }

    @JavascriptInterface
    fun onClose(): Unit {
        onClose.invoke()
    }
}

private fun buildGeetestHtml(captchaId: String, riskType: String): String {
    val cleanRiskType = riskType.trim()
    val riskAssignment = if (cleanRiskType.isNotEmpty()) {
        "config.riskType = \"$cleanRiskType\"; config.risk_type = \"$cleanRiskType\";"
    } else ""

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
                        captchaId: "$captchaId",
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
