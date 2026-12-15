package com.dd3boh.outertune.ui.dialog

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import com.dd3boh.outertune.source.lx.LxSourceSelection
import com.dd3boh.outertune.source.lx.LxUpdateAlert
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun LxSourceUpdatePrompt(canShow: Boolean) {
    val queue by LxSourceRuntime.pendingUpdateQueue.collectAsState()
    val current = queue.firstOrNull()
    if (!canShow || current == null) return

    LxSourceUpdateDialog(
        alert = current,
        remainingCount = (queue.size - 1).coerceAtLeast(0),
        onDismiss = { LxSourceRuntime.dismissUpdatePrompt(current.sourceId) },
    )
}

@Composable
fun LxSourceUpdateDialog(
    alert: LxUpdateAlert,
    remainingCount: Int = 0,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = LocalSnackbarHostState.current
    val coroutineScope = rememberCoroutineScope()

    var replacing by remember(alert.sourceId, alert.fingerprint) { mutableStateOf(false) }
    var errorMessage by remember(alert.sourceId, alert.fingerprint) { mutableStateOf<String?>(null) }
    var dismissChecked by remember(alert.sourceId, alert.fingerprint) { mutableStateOf(false) }

    LaunchedEffect(alert.sourceId, alert.fingerprint) {
        dismissChecked = LxSourceRuntime.isUpdateAlertDismissed(alert)
    }

    val safeUpdateUrl = remember(alert.updateUrl) {
        LxSourceSelection.validateExternalUpdateUrl(alert.updateUrl)
    }

    val replaceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            replacing = true
            errorMessage = null
            val scriptResult = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: error("无法读取所选脚本文件")
                }
            }
            scriptResult.fold(
                onSuccess = { script ->
                    LxSourceRuntime.replaceSourceFromScript(
                        targetSourceId = alert.sourceId,
                        newScript = script,
                        hintUrlOrName = uri.lastPathSegment.orEmpty(),
                    ).onSuccess { updated ->
                        val verText = updated.version?.takeIf { it.isNotBlank() }
                            ?.let { " v${it.removePrefix("v").removePrefix("V")}" }
                            .orEmpty()
                        onDismiss()
                        snackbarHostState.showSnackbar("「${updated.name}」已替换为新版本$verText")
                    }.onFailure { err ->
                        errorMessage = err.message ?: "替换失败，请检查所选脚本是否有效"
                    }
                },
                onFailure = { err ->
                    errorMessage = err.message ?: "无法读取所选脚本文件"
                },
            )
            replacing = false
        }
    }

    AlertDialog(
        modifier = Modifier.standardDialogModifier(),
        properties = StandardDialogProperties,
        shape = AppShapes.Large,
        containerColor = AppStyle.surfaces.sheetBackground,
        tonalElevation = 0.dp,
        onDismissRequest = { if (!replacing) onDismiss() },
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("「${alert.sourceName}」发现新版本")
                val subtitleParts = buildList {
                    alert.currentVersion?.takeIf { it.isNotBlank() }?.let {
                        add("当前版本 v${it.removePrefix("v").removePrefix("V")}")
                    }
                    if (remainingCount > 0) {
                        add("还有 $remainingCount 个音源待查看")
                    }
                }
                if (subtitleParts.isNotEmpty()) {
                    Text(
                        text = subtitleParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SelectionContainer {
                        Text(
                            text = alert.log,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .heightIn(max = 200.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                        )
                    }
                }

                if (safeUpdateUrl != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "下载地址",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = safeUpdateUrl,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(safeUpdateUrl))
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar("已复制下载链接")
                                    }
                                },
                                enabled = !replacing,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "复制链接",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                Text(
                    text = if (safeUpdateUrl != null) {
                        "点击「前往下载」在浏览器下载最新版 .js 脚本后，再点击「选择文件替换」即可原位更新。"
                    } else {
                        "请自行获取最新版 .js 脚本后，点击「选择文件替换」完成原位更新。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                errorMessage?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = !replacing) {
                            val next = !dismissChecked
                            dismissChecked = next
                            coroutineScope.launch {
                                LxSourceRuntime.setUpdateAlertDismissed(alert, next)
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = dismissChecked,
                        onCheckedChange = { checked ->
                            dismissChecked = checked
                            coroutineScope.launch {
                                LxSourceRuntime.setUpdateAlertDismissed(alert, checked)
                            }
                        },
                        enabled = !replacing,
                    )
                    Text(
                        text = "不再提示此次更新",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            if (safeUpdateUrl != null) {
                TextButton(
                    enabled = !replacing,
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(safeUpdateUrl))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }.onFailure {
                            errorMessage = "无法打开系统浏览器，请复制上方链接手动下载"
                        }
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInBrowser,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("前往下载", fontWeight = FontWeight.SemiBold)
                }
            }
            TextButton(
                enabled = !replacing,
                onClick = {
                    replaceLauncher.launch(arrayOf("application/javascript", "text/javascript", "text/plain", "*/*"))
                },
            ) {
                if (replacing) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text("选择文件替换")
            }
        },
        dismissButton = {
            TextButton(
                enabled = !replacing,
                onClick = onDismiss,
            ) {
                Text("关闭")
            }
        },
    )
}
