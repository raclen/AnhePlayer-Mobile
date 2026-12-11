package com.dd3boh.outertune.ui.screens.online

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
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
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.dd3boh.outertune.source.account.MusicWebSession
import com.dd3boh.outertune.source.account.MusicWebCookieSeed
import com.dd3boh.outertune.source.qq.QqWebLoginProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume

/** 静态脚本仅用于在官方入口页选中现有公开控件，不处理登录或凭证。 */
internal class MusicWebEntryAction(
    val script: String,
    val fallbackHint: String,
    val frameAction: MusicWebFrameAction? = null,
)

/** 仅在指定官方来源的文档中运行，不与网页交换消息。 */
internal class MusicWebFrameAction(val origin: String, val script: String)

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun MusicWebLoginPane(
    session: MusicWebSession,
    onSubmitCookie: suspend (String) -> String?,
    manualCheck: Int,
    reload: Int,
    modifier: Modifier = Modifier,
    entryAction: MusicWebEntryAction? = null,
    desktopLayout: Boolean = false,
    initialUrl: String = session.entryUrl,
    initialCookies: List<MusicWebCookieSeed> = emptyList(),
    freshSessionOnly: Boolean = false,
    expectedCallbackState: String? = null,
    onRestartLogin: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val submit by rememberUpdatedState(onSubmitCookie)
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
    var preparationJob by remember { mutableStateOf<Job?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var authorizationCallbackSeen by remember { mutableStateOf(expectedCallbackState == null) }
    var callbackRejected by remember { mutableStateOf(false) }
    var sessionPrepared by remember { mutableStateOf(false) }
    val tried = remember { mutableSetOf<String>() }
    val existingSessions = remember { mutableSetOf<String>() }

    fun isEntryPage(rawUrl: String?): Boolean {
        val url = rawUrl?.let(Uri::parse) ?: return false
        val entry = Uri.parse(session.entryUrl)
        return session.allowsNavigation(url) && url.host == entry.host &&
            url.encodedPath.orEmpty().trimEnd('/') == entry.encodedPath.orEmpty().trimEnd('/')
    }

    fun verify(manual: Boolean) {
        if (!sessionPrepared || callbackRejected || verifying || (!manual && (verificationError != null || failure))) return
        if (!authorizationCallbackSeen) {
            if (manual) verificationError = "请先在当前官方页面完成 QQ 授权"
            return
        }
        val manager = cookies ?: return
        val candidate = session.cookies(manager, view?.url).firstOrNull {
            (manual || it.identity !in tried) &&
                ((!freshSessionOnly && manual) || it.identity !in existingSessions)
        }
        if (candidate == null) {
            if (manual) verificationError = "还没有检测到登录，请先在官方网页完成授权"
            return
        }
        tried.add(candidate.identity)
        verifying = true
        verificationError = null
        val currentGeneration = generation
        verificationJob = scope.launch {
            try {
                val error = withTimeout(20_000) { submit(candidate.header) }
                if (currentGeneration == generation) verificationError = error
            } catch (_: TimeoutCancellationException) {
                if (currentGeneration == generation) verificationError = "账号验证超时，请重试验证或返回网页"
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (currentGeneration == generation) verificationError = "无法验证账号，请稍后重试"
            } finally {
                if (currentGeneration == generation) verifying = false
            }
        }
    }

    fun reloadPage() {
        // 授权回调可能含一次性 code；只能重建扫码事务，不能重复加载该回调。
        if (onRestartLogin != null) {
            generation++
            verificationJob?.cancel()
            preparationJob?.cancel()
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
        view?.loadUrl(initialUrl)
    }

    fun acceptCallback(url: Uri): Boolean {
        if (callbackRejected) return false
        val expected = expectedCallbackState ?: return true
        if (!QqWebLoginProtocol.isCallback(url.toString())) return true
        if (!session.allowsNavigation(url) || !QqWebLoginProtocol.matchesCallback(url.toString(), expected)) {
            failure = true
            callbackRejected = true
            authorizationCallbackSeen = false
            generation++
            verificationJob?.cancel()
            verifying = false
            verificationError = "QQ 授权回调与本次扫码不匹配，请重新扫码"
            return false
        }
        authorizationCallbackSeen = true
        return true
    }

    DisposableEffect(Unit) {
        onDispose {
            generation++
            verificationJob?.cancel()
            preparationJob?.cancel()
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
                preparationJob?.cancel()
                view = null
                cookies = null
                released.stopLoading()
                released.webViewClient = WebViewClient()
                released.destroy()
                session.releaseAfterWebView()
            },
            update = { it.visibility = if (verifying || verificationError != null || failure) View.INVISIBLE else View.VISIBLE },
            factory = { context ->
                WebView(context).apply {
                    view = this
                    cookies = session.createCookieManager(this).also { manager ->
                        // 旧会话不能参与自动验证；要求新会话的入口也不能由手动操作复用旧凭据。
                        if (entryAction != null || freshSessionOnly) {
                            session.cookies(manager, null).forEach { existingSessions.add(it.identity) }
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
                    entryAction?.frameAction?.let { action ->
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                            WebViewCompat.addDocumentStartJavaScript(this, action.script, setOf(action.origin))
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(v: WebView, request: WebResourceRequest): WebResourceResponse? {
                            // iframe POST 不一定触发导航回调；只核对官方回调请求，不读取响应或交换 code。
                            val expected = expectedCallbackState ?: return null
                            val raw = request.url.toString()
                            if (!QqWebLoginProtocol.isCallback(raw) || !QqWebLoginProtocol.hasCallbackQuery(raw)) return null
                            val valid = QqWebLoginProtocol.matchesCallback(raw, expected)
                            v.post { if (view === v) acceptCallback(request.url) }
                            return if (valid) null else WebResourceResponse(
                                "text/plain", "UTF-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(byteArrayOf()),
                            )
                        }

                        override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                            if (view !== v) return true
                            if ((request.isForMainFrame || expectedCallbackState != null) &&
                                !session.allowsNavigation(request.url)) return true
                            return !acceptCallback(request.url)
                        }

                        override fun onPageStarted(v: WebView, url: String, favicon: Bitmap?) {
                            if (view !== v) return
                            entryActionFailed = false
                            if (!session.allowsNavigation(Uri.parse(url)) || !acceptCallback(Uri.parse(url))) {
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
                            if (!session.allowsNavigation(Uri.parse(url)) || !acceptCallback(Uri.parse(url))) {
                                v.stopLoading()
                                loading = false
                                failure = true
                                return
                            }
                            loading = false
                            completedLoad++
                        }

                        override fun onReceivedSslError(v: WebView, handler: SslErrorHandler, error: SslError) {
                            handler.cancel()
                            if (view === v) {
                                loading = false
                                failure = true
                            }
                        }

                        override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                            if (request.isForMainFrame) failure = true
                        }

                        override fun onReceivedHttpError(v: WebView, request: WebResourceRequest, error: WebResourceResponse) {
                            if (request.isForMainFrame) failure = true
                        }
                    }
                    val webView = this
                    val manager = cookies ?: return@apply
                    preparationJob = scope.launch {
                        try {
                            if (!session.allowsNavigation(Uri.parse(initialUrl))) {
                                verificationError = "官方登录地址无效，请重新登录"
                                return@launch
                            }
                            if (initialCookies.isNotEmpty() && !session.canIsolateLogin()) {
                                loading = false
                                verificationError = "当前系统 WebView 不支持安全承接扫码授权，请更新 WebView 或改用网页登录"
                                return@launch
                            }
                            session.seedCookies(manager, initialCookies)
                            if (view !== webView) return@launch
                            sessionPrepared = true
                            webView.loadUrl(initialUrl)
                        } catch (_: TimeoutCancellationException) {
                            if (view === webView) {
                                loading = false
                                verificationError = "承接官方授权会话超时，请重新扫码"
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            if (view === webView) {
                                loading = false
                                verificationError = "无法承接官方授权会话，请重新登录"
                            }
                        }
                    }
                }
            },
        )

        if (loading && !failure && verificationError == null && !verifying) {
            LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
        if (failure || verifying || verificationError != null) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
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
                                TextButton(onClick = { verificationError = null }) { Text("返回网页") }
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
