package com.dd3boh.outertune.ui.screens.online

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.source.netease.neteaseWebLogin
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.viewmodels.QrUiState
import kotlinx.coroutines.launch

private enum class LoginMethod(val label: String) { QR("扫码登录"), WEB("网页登录"), COOKIE("手动登录") }

@Composable
internal fun NeteaseLoginDialog(
    qrState: QrUiState,
    onDismiss: () -> Unit,
    onRefreshQr: () -> Unit,
    onStopQr: () -> Unit,
    onSubmitCookie: suspend (String) -> String?,
) {
    var method by rememberSaveable { mutableStateOf(LoginMethod.QR) }
    var menuOpen by remember { mutableStateOf(false) }
    var manualCheck by remember { mutableIntStateOf(0) }
    var reload by remember { mutableIntStateOf(0) }

    MusicLoginPage(
        title = if (method == LoginMethod.COOKIE) "手动登录" else "网易云登录",
        onBack = { if (method == LoginMethod.COOKIE) method = LoginMethod.WEB else onDismiss() },
        tabs = if (method == LoginMethod.COOKIE) null else {
            {
                SingleChoiceSegmentedButtonRow {
                    listOf(LoginMethod.QR, LoginMethod.WEB).forEachIndexed { index, tab ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index, count = 2),
                            onClick = { method = tab },
                            selected = method == tab,
                            icon = {},
                        ) { Text(tab.label, maxLines = 1) }
                    }
                }
            }
        },
        actions = {
            if (method != LoginMethod.COOKIE) {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreVert, "更多登录选项")
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        shape = AppShapes.Medium,
                        containerColor = AppStyle.surfaces.popupBackground,
                        border = AppStyle.hairlineBorder,
                        tonalElevation = 0.dp,
                    ) {
                        if (method == LoginMethod.WEB) {
                            DropdownMenuItem(text = { Text("验证当前登录") }, onClick = { menuOpen = false; manualCheck++ })
                            DropdownMenuItem(text = { Text("重新加载网页") }, onClick = { menuOpen = false; reload++ })
                        }
                        DropdownMenuItem(text = { Text("手动输入 Cookie") }, onClick = { menuOpen = false; method = LoginMethod.COOKIE })
                    }
                }
            }
        },
    ) {
        when (method) {
            LoginMethod.QR -> {
                DisposableEffect(Unit) {
                    onRefreshQr()
                    onDispose(onStopQr)
                }
                Box(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                    QrLoginTabContent(qrState, onRefreshQr)
                }
            }
            LoginMethod.WEB -> MusicWebLoginPane(neteaseWebLogin, { cookie, _ -> onSubmitCookie(cookie) }, manualCheck, reload)
            LoginMethod.COOKIE -> ManualNeteaseLogin(onSubmitCookie)
        }
    }
}

@Composable
private fun ManualNeteaseLogin(onSubmitCookie: suspend (String) -> String?) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var cookie by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
        CookieLoginTabContent(
            cookieInput = cookie,
            onCookieChange = { cookie = it; error = null },
            cookieError = error,
            isSubmitting = submitting,
            onPaste = { clipboard.getText()?.text?.let { cookie = it; error = null } },
            onSubmit = {
                if (cookie.isBlank()) {
                    error = "请输入自己的网易云 Cookie 或 MUSIC_U 凭证"
                } else {
                    submitting = true
                    scope.launch {
                        error = onSubmitCookie(cookie)
                        submitting = false
                    }
                }
            },
        )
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

        if (qrState.qrBitmap != null && qrState.error != null) {
            Text(qrState.error, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            Button(onClick = onRefreshQr) { Text("重新生成二维码") }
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
            enabled = !isSubmitting,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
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
                enabled = !isSubmitting,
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
