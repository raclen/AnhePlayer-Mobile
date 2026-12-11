package com.dd3boh.outertune.ui.screens.online

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.SystemClock
import android.view.View
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.dd3boh.outertune.source.account.MusicWebCookie
import com.dd3boh.outertune.source.account.MusicWebQrCaptureState
import com.dd3boh.outertune.source.account.MusicWebSession
import com.dd3boh.outertune.source.account.MusicWebVerificationAttempts
import com.dd3boh.outertune.source.account.MusicWebVerificationSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

internal const val MUSIC_WEB_QR_STATE_CHANNEL = "anheMusicQrDisplay"

/** 静态脚本仅用于在官方入口页选中现有公开控件，不处理登录或凭证。 */
internal class MusicWebEntryAction(
    val script: String,
    val fallbackHint: String,
    val frameAction: MusicWebFrameAction? = null,
    val captureContainerScript: String? = null,
)

/** 仅在指定官方来源运行；不读取二维码内容或授权数据。 */
internal class MusicWebFrameAction(val origin: String, val script: String)

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MusicWebLoginPane(
    session: MusicWebSession,
    onSubmitCookie: suspend (String, suspend () -> Boolean) -> String?,
    manualCheck: Int,
    reload: Int,
    modifier: Modifier = Modifier,
    entryAction: MusicWebEntryAction? = null,
    desktopLayout: Boolean = false,
    freshSessionOnly: Boolean = false,
    onRestartLogin: (() -> Unit)? = null,
    onQrCaptureAllowed: ((Boolean) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val submit by rememberUpdatedState(onSubmitCookie)
    val captureChanged by rememberUpdatedState(onQrCaptureAllowed)
    val qrCapture = remember { MusicWebQrCaptureState() }
    var view by remember { mutableStateOf<WebView?>(null) }
    var cookies by remember { mutableStateOf<CookieManager?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var verificationError by remember { mutableStateOf<String?>(null) }
    var entryActionFailed by remember { mutableStateOf(false) }
    var entryActionAttempted by remember { mutableStateOf(false) }
    var completedLoad by remember { mutableIntStateOf(0) }
    var pollsLeft by remember { mutableIntStateOf(150) }
    var pollCycle by remember { mutableIntStateOf(0) }
    var lastManualCheck by remember { mutableIntStateOf(manualCheck) }
    var lastReload by remember { mutableIntStateOf(reload) }
    var verificationJob by remember { mutableStateOf<Job?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var sessionPrepared by remember { mutableStateOf(false) }
    val tried = remember { mutableSetOf<String>() }
    val existingSessions = remember { mutableSetOf<String>() }
    val freshAttempts = remember { MusicWebVerificationAttempts() }

    fun isEntryPage(rawUrl: String?): Boolean {
        val url = rawUrl?.let(Uri::parse) ?: return false
        val entry = Uri.parse(session.entryUrl)
        return session.allowsNavigation(url) && url.host == entry.host &&
            url.encodedPath.orEmpty().trimEnd('/') == entry.encodedPath.orEmpty().trimEnd('/')
    }

    fun resetQrCapture() {
        qrCapture.reset()
        captureChanged?.invoke(false)
    }

    fun updateQrCapture() {
        captureChanged?.invoke(
            sessionPrepared && !loading && !failure && !verifying && verificationError == null &&
                lifecycle.currentState == Lifecycle.State.RESUMED && isEntryPage(view?.url) &&
                qrCapture.isAllowed(SystemClock.elapsedRealtime()),
        )
    }

    fun availableCookies(manual: Boolean): Sequence<MusicWebCookie> {
        val manager = cookies ?: return emptySequence()
        return session.cookies(manager, view?.url).filter {
            (freshSessionOnly || manual || it.identity !in tried) &&
                ((!freshSessionOnly && manual) || it.identity !in existingSessions)
        }
    }

    fun verify(manual: Boolean) {
        if (!sessionPrepared || verifying || (freshSessionOnly && (loading || failure)) ||
            (!manual && (failure || (!freshSessionOnly && verificationError != null)))) return
        val available = if (freshSessionOnly) availableCookies(manual).toList() else emptyList()
        val candidate = if (freshSessionOnly) {
            if (manual) freshAttempts.reset()
            freshAttempts.take(available, SystemClock.elapsedRealtime(), manual)
        } else {
            availableCookies(manual).firstOrNull()
        }
        if (candidate == null) {
            if (manual) {
                resetQrCapture()
                verificationError = "还没有检测到登录，请先在官方网页完成授权"
            }
            return
        }
        resetQrCapture()
        if (!freshSessionOnly) tried.add(candidate.identity)
        verifying = true
        verificationError = null
        val currentGeneration = generation
        val currentView = view
        val submitted = if (freshSessionOnly) MusicWebVerificationSnapshot(candidate, available) else null
        verificationJob = scope.launch {
            val error = try {
                withTimeout(20_000) {
                    submit(candidate.header) {
                        withContext(Dispatchers.Main.immediate) {
                            currentGeneration == generation && view === currentView && sessionPrepared &&
                                (submitted == null || (!loading && !failure && submitted.isCurrent(availableCookies(manual = false))))
                        }
                    }
                }
            } catch (_: TimeoutCancellationException) {
                "账号验证超时，请重试验证或返回网页"
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                "无法验证账号，请稍后重试"
            } finally {
                if (currentGeneration == generation) verifying = false
            }
            if (currentGeneration == generation && (!freshSessionOnly || manual || pollsLeft == 0 ||
                    !freshAttempts.canRetry(availableCookies(manual = false).toList()))) {
                verificationError = error
            }
        }
    }

    fun reloadPage() {
        // 授权回调可能含一次性 code；只能重建扫码事务，不能重复加载该回调。
        resetQrCapture()
        if (onRestartLogin != null) {
            generation++
            verificationJob?.cancel()
            verifying = false
            sessionPrepared = false
            onRestartLogin()
            return
        }
        if (verifying) return
        verificationError = null
        failure = false
        entryActionFailed = false
        entryActionAttempted = false
        loading = true
        pollsLeft = 150
        pollCycle++
        view?.loadUrl(session.entryUrl)
    }

    DisposableEffect(Unit) {
        onDispose {
            generation++
            verificationJob?.cancel()
            resetQrCapture()
        }
    }

    LaunchedEffect(lifecycle, onQrCaptureAllowed != null) {
        if (onQrCaptureAllowed == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                while (true) {
                    updateQrCapture()
                    delay(200)
                }
            } finally {
                resetQrCapture()
            }
        }
    }

    LaunchedEffect(lifecycle, pollCycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // 移动页可在不导航的情况下写入 Cookie。只在前台等待，退出当前页即停止。
            while (pollsLeft > 0) {
                verify(manual = false)
                pollsLeft--
                delay(1_200)
            }
        }
    }
    LaunchedEffect(manualCheck) {
        if (lastManualCheck != manualCheck) {
            lastManualCheck = manualCheck
            verify(manual = true)
        }
    }
    LaunchedEffect(reload) {
        if (lastReload != reload) {
            lastReload = reload
            reloadPage()
        }
    }
    LaunchedEffect(view, completedLoad, loading, failure, entryAction, lifecycle) {
        val webView = view ?: return@LaunchedEffect
        val action = entryAction ?: return@LaunchedEffect
        if (loading || failure || completedLoad == 0 || !isEntryPage(webView.url)) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (entryActionAttempted || !isEntryPage(webView.url)) return@repeatOnLifecycle
            val selected = withTimeoutOrNull(8_000) {
                while (isEntryPage(webView.url)) {
                    val result = suspendCancellableCoroutine { continuation ->
                        webView.evaluateJavascript(action.script) { response ->
                            if (continuation.isActive) continuation.resume(response == "true")
                        }
                    }
                    if (result) return@withTimeoutOrNull true
                    delay(300)
                }
                false
            }
            if (isEntryPage(webView.url)) {
                entryActionAttempted = true
                entryActionFailed = selected != true
            }
        }
    }

    Box(modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            onRelease = { released ->
                generation++
                verificationJob?.cancel()
                resetQrCapture()
                view = null
                cookies = null
                released.stopLoading()
                released.webViewClient = WebViewClient()
                released.destroy()
                session.releaseAfterWebView()
            },
            update = {
                val hide = failure || (!freshSessionOnly && (verifying || verificationError != null))
                it.visibility = if (hide) View.INVISIBLE else View.VISIBLE
            },
            factory = { context ->
                WebView(context).apply {
                    view = this
                    cookies = session.createCookieManager(this).also { manager ->
                        // 旧会话不能参与自动验证；要求新会话的入口也不能由手动操作复用旧凭据。
                        if (entryAction != null || freshSessionOnly) {
                            existingSessions.addAll(session.existingIdentities(manager))
                        }
                    }
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        val agent = userAgentString.replace("; wv", "")
                        userAgentString = when {
                            desktopLayout -> desktopUserAgent(agent)
                            session.widePage || "Mobile" in agent -> agent
                            else -> agent.replace(" Safari/", " Mobile Safari/")
                        }
                        useWideViewPort = true
                        loadWithOverviewMode = session.widePage
                        setSupportZoom(session.widePage)
                        builtInZoomControls = session.widePage
                        displayZoomControls = false
                    }
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                        val frame = entryAction?.frameAction
                        val containerScript = entryAction?.captureContainerScript
                        if (onQrCaptureAllowed != null && frame != null && containerScript != null &&
                            WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                            val entry = Uri.parse(session.entryUrl)
                            val origin = "${entry.scheme}://${entry.encodedAuthority}"
                            val connectHost = Uri.parse(frame.origin).host
                            WebViewCompat.addWebMessageListener(this, MUSIC_WEB_QR_STATE_CHANNEL, setOf(origin, frame.origin)) {
                                    sender, message, source, mainFrame, _ ->
                                val expectedHost = if (mainFrame) entry.host else connectHost
                                if (sender === view && expectedHost != null && source.scheme == "https" &&
                                    source.userInfo == null && source.port in setOf(-1, 443) && source.host == expectedHost &&
                                    isEntryPage(sender.url) && lifecycle.currentState == Lifecycle.State.RESUMED &&
                                    message.type == WebMessageCompat.TYPE_STRING) {
                                    val visible = when (message.data) {
                                        "qr-visible" -> true
                                        "qr-hidden" -> false
                                        else -> null
                                    }
                                    if (visible != null) {
                                        qrCapture.report(mainFrame, visible, SystemClock.elapsedRealtime())
                                        updateQrCapture()
                                    }
                                }
                            }
                            WebViewCompat.addDocumentStartJavaScript(this, containerScript, setOf(origin))
                        }
                        frame?.let { WebViewCompat.addDocumentStartJavaScript(this, it.script, setOf(it.origin)) }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                            if (view !== v) return true
                            if (request.isForMainFrame) resetQrCapture()
                            return request.isForMainFrame && !session.allowsNavigation(request.url)
                        }

                        override fun onPageStarted(v: WebView, url: String, favicon: Bitmap?) {
                            if (view !== v) return
                            resetQrCapture()
                            entryActionFailed = false
                            if (!session.allowsNavigation(Uri.parse(url))) {
                                v.stopLoading()
                                loading = false
                                failure = true
                                return
                            }
                            loading = true
                            failure = false
                        }

                        override fun onPageFinished(v: WebView, url: String) {
                            if (view !== v) return
                            if (!session.allowsNavigation(Uri.parse(url))) {
                                resetQrCapture()
                                v.stopLoading()
                                loading = false
                                failure = true
                                return
                            }
                            loading = false
                            completedLoad++
                            updateQrCapture()
                        }

                        override fun onReceivedSslError(v: WebView, handler: SslErrorHandler, error: SslError) {
                            handler.cancel()
                            if (view === v) {
                                resetQrCapture()
                                loading = false
                                failure = true
                            }
                        }

                        override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (view === v && request.isForMainFrame) {
                                resetQrCapture()
                                failure = true
                            }
                        }

                        override fun onReceivedHttpError(v: WebView, request: WebResourceRequest, error: WebResourceResponse) {
                            if (view === v && request.isForMainFrame) {
                                resetQrCapture()
                                failure = true
                            }
                        }
                    }
                    if (session.allowsNavigation(Uri.parse(session.entryUrl))) {
                        sessionPrepared = true
                        loadUrl(session.entryUrl)
                    } else {
                        loading = false
                        verificationError = "官方登录地址无效，请重新登录"
                    }
                }
            },
        )

        if (loading && !failure && verificationError == null && !verifying) {
            LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
        if (failure || verifying || verificationError != null) {
            // QQ 回调可能还在同一个 WebView 延迟写入会话；校验进度不能隐藏或中断它。
            val resultModifier = if (freshSessionOnly && !failure) Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                else Modifier.fillMaxSize()
            Box(resultModifier.background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (verifying) CircularProgressIndicator()
                    Text(
                        when {
                            verifying -> "正在验证账号…"
                            verificationError != null -> verificationError.orEmpty()
                            else -> "官方登录页暂时无法加载，请检查网络后重试"
                        },
                        textAlign = TextAlign.Center,
                    )
                    if (!verifying) {
                        FlowRow(horizontalArrangement = Arrangement.Center) {
                            if (verificationError != null) {
                                Button(onClick = { verify(manual = true) }) { Text("重试验证") }
                                TextButton(onClick = { verificationError = null }) { Text(if (freshSessionOnly) "关闭提示" else "返回网页") }
                            } else {
                                Button(onClick = ::reloadPage) { Text("重新加载") }
                            }
                        }
                    }
                }
            }
        } else if (entryActionFailed && entryAction != null && !loading) {
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Text(
                    entryAction.fallbackHint,
                    modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
            }
        } else if (pollsLeft == 0 && !loading) {
            TextButton(onClick = { verify(manual = true) }, modifier = Modifier.align(Alignment.BottomCenter)) {
                Text("已完成网页登录，点击验证")
            }
        }
    }
}

private val chromeVersion = Regex("Chrome/([0-9.]+)")

private fun desktopUserAgent(defaultAgent: String): String {
    val version = chromeVersion.find(defaultAgent)?.groupValues?.get(1) ?: return defaultAgent
    return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$version Safari/537.36"
}
