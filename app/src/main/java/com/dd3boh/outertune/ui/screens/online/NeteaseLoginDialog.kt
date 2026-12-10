package com.dd3boh.outertune.ui.screens.online

import android.annotation.SuppressLint
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dd3boh.outertune.viewmodels.QrUiState
import kotlinx.coroutines.launch

private const val NETEASE_WEB_ORIGIN = "https://music.163.com"
private const val NETEASE_LOGIN_URL = "$NETEASE_WEB_ORIGIN/#/login"

@Composable
fun NeteaseLoginDialog(
    qrState: QrUiState,
    onDismiss: () -> Unit,
    onRefreshQr: () -> Unit,
    onStopQr: () -> Unit,
    onSubmitCookie: suspend (String) -> String?,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var cookieInput by remember { mutableStateOf("") }
    var cookieError by remember { mutableStateOf<String?>(null) }
    val clipboardManager = LocalClipboardManager.current
    // 平板横屏不把手机弹窗简单拉伸：扫码/Cookie 表单限宽，网页登录保留更宽的可视区域。
    val maxDialogWidth = if (selectedTab == 1) 900.dp else 600.dp

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = if (selectedTab == 1) 8.dp else 16.dp, vertical = 8.dp)
                .widthIn(max = maxDialogWidth)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp)),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(if (selectedTab == 1) 14.dp else 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "网易云音乐账号登录",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭")
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Tabs: 扫码登录 / 网页登录 / Cookie 登录
                PrimaryTabRow(
                    selectedTabIndex = selectedTab,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("扫码登录") },
                        icon = { Icon(Icons.Rounded.QrCodeScanner, null, Modifier.size(18.dp)) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("网页登录") },
                        icon = { Icon(Icons.Rounded.Language, null, Modifier.size(18.dp)) }
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        text = { Text("Cookie") },
                        icon = { Icon(Icons.Rounded.ContentPaste, null, Modifier.size(18.dp)) }
                    )
                }

                Spacer(Modifier.height(16.dp))

                when (selectedTab) {
                    0 -> {
                        DisposableEffect(Unit) {
                            onRefreshQr()
                            onDispose { onStopQr() }
                        }
                        QrLoginTabContent(qrState, onRefreshQr)
                    }
                    1 -> WebLoginTabContent(onSubmitCookie)
                    2 -> {
                        val scope = rememberCoroutineScope()
                        var isSubmittingCookie by remember { mutableStateOf(false) }
                        CookieLoginTabContent(
                            cookieInput = cookieInput,
                            onCookieChange = {
                                cookieInput = it
                                cookieError = null
                            },
                            cookieError = cookieError,
                            isSubmitting = isSubmittingCookie,
                            onPaste = {
                                clipboardManager.getText()?.text?.let {
                                    cookieInput = it
                                    cookieError = null
                                }
                            },
                            onSubmit = {
                                if (cookieInput.isBlank()) {
                                    cookieError = "请输入 Cookie 或 MUSIC_U 凭证"
                                    return@CookieLoginTabContent
                                }
                                isSubmittingCookie = true
                                cookieError = null
                                scope.launch {
                                    cookieError = onSubmitCookie(cookieInput)
                                    isSubmittingCookie = false
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QrLoginTabContent(
    qrState: QrUiState,
    onRefreshQr: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(220.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (qrState.isLoading) {
                CircularProgressIndicator()
            } else if (qrState.qrBitmap != null) {
                Image(
                    bitmap = qrState.qrBitmap.asImageBitmap(),
                    contentDescription = "登录二维码",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp)
                )

                if (qrState.isExpired) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f))
                            .clickable(onClick = onRefreshQr),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "二维码已过期\n点击刷新",
                                color = MaterialTheme.colorScheme.onPrimary,
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            } else if (qrState.error != null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = qrState.error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onRefreshQr) {
                        Text("重试生成")
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = qrState.statusText,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = if (qrState.isSuccess) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )

        Spacer(Modifier.height(4.dp))

        Text(
            text = "支持手机网易云音乐扫码快速授权",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebLoginTabContent(
    onSubmitCookie: suspend (String) -> String?,
) {
    val scope = rememberCoroutineScope()
    var verifying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var lastToken by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val configuration = LocalConfiguration.current
    val webViewHeight = (configuration.screenHeightDp.dp * 0.62f).coerceIn(400.dp, 600.dp)

    fun verify(manual: Boolean) {
        if (verifying || (!manual && error != null)) return
        // 只读取网易云音乐站点的凭证，不读取重定向页面的 Cookie。
        val cookie = CookieManager.getInstance().getCookie(NETEASE_WEB_ORIGIN).orEmpty()
        val token = cookie.splitToSequence(';').map { it.trim() }
            .firstOrNull { it.startsWith("MUSIC_U=") }?.substringAfter('=')
        if (token.isNullOrBlank()) {
            if (manual) error = "网页中没有有效登录凭证，请返回网页重新登录"
            return
        }
        if (!manual && token == lastToken) return
        lastToken = token
        error = null
        verifying = true
        scope.launch {
            error = onSubmitCookie(cookie)
            verifying = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(webViewHeight)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "请在网易云网页完成登录",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = { verify(manual = true) }, enabled = !verifying && error == null) {
                Text("验证当前登录")
            }
            IconButton(
                onClick = { webViewRef?.reload() },
                enabled = !verifying && error == null,
                modifier = Modifier.size(26.dp)
            ) {
                Icon(
                    Icons.Rounded.Refresh,
                    contentDescription = "刷新页面",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                onRelease = { view ->
                    webViewRef = null
                    view.stopLoading()
                    view.webViewClient = WebViewClient()
                    view.destroy()
                },
                update = { it.visibility = if (verifying || error != null) View.INVISIBLE else View.VISIBLE },
                factory = { context ->
                    WebView(context).apply {
                        webViewRef = this
                        isVerticalScrollBarEnabled = true
                        isHorizontalScrollBarEnabled = true
                        scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY

                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true

                            // 启用手势双指缩放，隐藏系统默认控件
                            setSupportZoom(true)
                            builtInZoomControls = true
                            displayZoomControls = false

                            // 宽视口与自适应屏幕总览
                            useWideViewPort = true
                            loadWithOverviewMode = true

                            defaultTextEncodingName = "UTF-8"
                            cacheMode = WebSettings.LOAD_DEFAULT

                            userAgentString =
                                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
                        }

                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (view === webViewRef && url?.startsWith("$NETEASE_WEB_ORIGIN/") == true) {
                                    verify(manual = false)
                                }
                            }
                        }
                        loadUrl(NETEASE_LOGIN_URL)
                    }
                }
            )

            val failure = error
            if (verifying || failure != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (failure == null) {
                            CircularProgressIndicator()
                            Text("检测到登录凭证，正在验证账号…")
                        } else {
                            Text(failure, textAlign = TextAlign.Center)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { verify(manual = true) }) { Text("重试验证") }
                                Button(onClick = {
                                    // 保留上次尝试的标记，避免返回网页后同一旧凭证再次盖住页面。
                                    error = null
                                    webViewRef?.loadUrl(NETEASE_LOGIN_URL)
                                }) { Text("返回网页登录") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CookieLoginTabContent(
    cookieInput: String,
    onCookieChange: (String) -> Unit,
    cookieError: String?,
    isSubmitting: Boolean,
    onPaste: () -> Unit,
    onSubmit: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OutlinedTextField(
            value = cookieInput,
            onValueChange = onCookieChange,
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp),
            placeholder = {
                Text(
                    text = "在此粘贴包含 MUSIC_U 的网易云 Cookie 字符串...",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            shape = RoundedCornerShape(12.dp),
            isError = cookieError != null
        )

        AnimatedVisibility(visible = cookieError != null) {
            Text(
                text = cookieError.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
            )
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onPaste,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Icon(Icons.Rounded.ContentPaste, contentDescription = null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("粘贴剪贴板")
            }

            Button(
                onClick = onSubmit,
                enabled = !isSubmitting,
                modifier = Modifier.weight(1f)
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text("确认登录")
                }
            }
        }
    }
}
