package com.dd3boh.outertune.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton as M3IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.R
import com.dd3boh.outertune.backup.RestoreMode
import com.dd3boh.outertune.backup.SyncDirection
import com.dd3boh.outertune.backup.WebDavSyncPhase
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.constants.WebDavAutoSyncKey
import com.dd3boh.outertune.constants.WebDavResumeModeKey
import com.dd3boh.outertune.constants.WebDavSyncLxSourcesKey
import com.dd3boh.outertune.constants.WebDavSyncOnlinePlaylistsKey
import com.dd3boh.outertune.constants.WebDavSyncRadioKey
import com.dd3boh.outertune.constants.WebDavSyncSongsKey
import com.dd3boh.outertune.constants.WebDavUrlKey
import com.dd3boh.outertune.constants.WebDavUsernameKey
import com.dd3boh.outertune.ui.component.AdaptiveGlassScreen
import com.dd3boh.outertune.ui.component.PreferenceEntry
import com.dd3boh.outertune.ui.component.PreferenceGroupTitle
import com.dd3boh.outertune.ui.component.SwitchPreference
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.ui.dialog.TextFieldDialog
import com.dd3boh.outertune.ui.utils.backToMain
import com.dd3boh.outertune.utils.rememberPreference
import com.dd3boh.outertune.viewmodels.BackupViewModel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupSettingsScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: BackupViewModel = hiltViewModel(),
) {
    val snackbarHostState = LocalSnackbarHostState.current
    val coroutineScope = rememberCoroutineScope()

    val (webdavUrl, onUrlChange) = rememberPreference(WebDavUrlKey, "")
    val (webdavUsername, onUsernameChange) = rememberPreference(WebDavUsernameKey, "")
    val (autoSync, onAutoSyncChange) = rememberPreference(WebDavAutoSyncKey, false)
    val (resumeModeKey, onResumeModeChange) = rememberPreference(WebDavResumeModeKey, "append")
    val (syncSongs, onSyncSongsChange) = rememberPreference(WebDavSyncSongsKey, true)
    val (syncRadio, onSyncRadioChange) = rememberPreference(WebDavSyncRadioKey, true)
    val (syncOnlinePlaylists, onSyncOnlinePlaylistsChange) =
        rememberPreference(WebDavSyncOnlinePlaylistsKey, true)
    val (syncLxSources, onSyncLxSourcesChange) = rememberPreference(WebDavSyncLxSourcesKey, false)
    val hasPassword by viewModel.hasPassword.collectAsState()
    val syncStatus by viewModel.syncStatus.collectAsState()

    var operating by remember { mutableStateOf(false) }
    var showUrlDialog by remember { mutableStateOf(false) }
    var showUsernameDialog by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var showOverwriteConfirm by remember { mutableStateOf(false) }
    var showLxSourcesConfirm by remember { mutableStateOf(false) }

    val restoreMode = if (resumeModeKey == "overwrite") RestoreMode.OVERWRITE else RestoreMode.APPEND
    val isConfigured = webdavUrl.isNotBlank() && webdavUsername.isNotBlank() && hasPassword
    val isBusy = operating || syncStatus.phase == WebDavSyncPhase.SYNCING

    fun showMessage(message: String) {
        coroutineScope.launch {
            snackbarHostState.showSnackbar(message)
        }
    }

    fun directionLabel(direction: SyncDirection?): String = when (direction) {
        SyncDirection.PUSH -> "已上传到远程"
        SyncDirection.PULL -> "已从远程同步"
        SyncDirection.MERGE -> "已合并双端数据"
        SyncDirection.NOOP, null -> "已是最新"
    }

    fun testConnection() {
        val password = viewModel.readPassword()
        if (webdavUrl.isBlank() || webdavUsername.isBlank() || password.isEmpty()) {
            showMessage("请先完整填写 WebDAV 地址、账号和密码")
            return
        }
        operating = true
        coroutineScope.launch {
            try {
                viewModel.testConnection(webdavUrl, webdavUsername, password)
                    .onSuccess { showMessage("WebDAV 连接成功") }
                    .onFailure { err -> showMessage("连接失败：${err.message ?: "请检查地址与凭据"}") }
            } finally {
                operating = false
            }
        }
    }

    fun triggerSync() {
        if (!isConfigured) {
            showMessage("请先完整填写 WebDAV 地址、账号和密码")
            return
        }
        operating = true
        coroutineScope.launch {
            try {
                viewModel.syncNow()
                    .onSuccess { summary ->
                        showMessage("同步完成：${directionLabel(summary.direction)}")
                    }
                    .onFailure { err ->
                        showMessage("同步失败：${err.message ?: "请检查网络或账号配置"}")
                    }
            } finally {
                operating = false
            }
        }
    }

    fun triggerRestore(mode: RestoreMode) {
        operating = true
        coroutineScope.launch {
            try {
                viewModel.restoreFromWebDav(mode)
                    .onSuccess { summary ->
                        showMessage("恢复成功：已处理 ${summary.sheetsCount} 个歌单")
                    }
                    .onFailure { err ->
                        showMessage("恢复失败：${err.message ?: "未知错误"}")
                    }
            } finally {
                operating = false
            }
        }
    }

    if (showUrlDialog) {
        TextFieldDialog(
            icon = { Icon(Icons.Rounded.Link, null) },
            title = { Text("WebDAV 服务器地址") },
            initialTextFieldValue = TextFieldValue(webdavUrl, TextRange(webdavUrl.length)),
            placeholder = { Text("https://dav.example.com") },
            keyboardType = KeyboardType.Uri,
            isInputValid = { it.trim().startsWith("http://", true) || it.trim().startsWith("https://", true) },
            onDone = { value -> onUrlChange(value.trim()) },
            onDismiss = { showUrlDialog = false },
        )
    }

    if (showUsernameDialog) {
        TextFieldDialog(
            icon = { Icon(Icons.Rounded.Person, null) },
            title = { Text("WebDAV 账号") },
            initialTextFieldValue = TextFieldValue(webdavUsername, TextRange(webdavUsername.length)),
            placeholder = { Text("输入账号") },
            onDone = { value -> onUsernameChange(value.trim()) },
            onDismiss = { showUsernameDialog = false },
        )
    }

    if (showPasswordDialog) {
        var passwordInput by remember { mutableStateOf(viewModel.readPassword()) }
        var passwordVisible by remember { mutableStateOf(false) }
        DefaultDialog(
            onDismiss = { showPasswordDialog = false },
            icon = { Icon(Icons.Rounded.Lock, null) },
            title = { Text("WebDAV 密码") },
            buttons = {
                TextButton(onClick = { showPasswordDialog = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
                TextButton(
                    enabled = passwordInput.isNotEmpty(),
                    onClick = {
                        viewModel.savePassword(passwordInput)
                        showPasswordDialog = false
                    },
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        ) {
            OutlinedTextField(
                value = passwordInput,
                onValueChange = { passwordInput = it },
                singleLine = true,
                placeholder = { Text("输入密码或应用专用密码") },
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    M3IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = null,
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    imeAction = ImeAction.Done,
                    keyboardType = KeyboardType.Password,
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (passwordInput.isNotEmpty()) {
                            viewModel.savePassword(passwordInput)
                            showPasswordDialog = false
                        }
                    },
                ),
            )
        }
    }

    if (showOverwriteConfirm) {
        DefaultDialog(
            onDismiss = { showOverwriteConfirm = false },
            icon = { Icon(Icons.Rounded.Restore, null) },
            title = { Text("确认覆盖恢复") },
            buttons = {
                TextButton(onClick = { showOverwriteConfirm = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
                TextButton(
                    onClick = {
                        showOverwriteConfirm = false
                        triggerRestore(RestoreMode.OVERWRITE)
                    },
                ) {
                    Text("确认覆盖")
                }
            },
        ) {
            Text(
                text = "覆盖模式会使用远端内容替换当前已开启同步的在线收藏、歌单、电台与音源设置（本地音频文件与平台登录态不受影响），是否继续？",
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }

    if (showLxSourcesConfirm) {
        DefaultDialog(
            onDismiss = { showLxSourcesConfirm = false },
            icon = { Icon(Icons.Rounded.CloudUpload, null) },
            title = { Text("同步洛雪音源脚本") },
            buttons = {
                TextButton(onClick = { showLxSourcesConfirm = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
                TextButton(
                    onClick = {
                        showLxSourcesConfirm = false
                        onSyncLxSourcesChange(true)
                    },
                ) {
                    Text("确认开启")
                }
            },
        ) {
            Text(
                text = "开启后会把已导入的音源脚本原文上传到你的 WebDAV，脚本内可能含有令牌或私有配置。平台账号密码、登录态和账号歌单不会上传。",
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }

    val syncStatusText = when (syncStatus.phase) {
        WebDavSyncPhase.SYNCING -> "正在与远程同步歌单与收藏..."
        WebDavSyncPhase.ERROR -> "同步失败：${syncStatus.error ?: "请检查网络或配置"}"
        WebDavSyncPhase.IDLE, WebDavSyncPhase.SUCCESS -> {
            syncStatus.lastSyncAt?.let { ts ->
                "上次同步：${formatTimestamp(ts)}（${directionLabel(syncStatus.lastDirection)}）"
            } ?: "尚未执行同步（远端目录：/AnhePlayer/）"
        }
    }

    AdaptiveGlassScreen(
        title = "备份与同步",
        navController = navController,
        scrollBehavior = scrollBehavior,
    ) {
        SettingsContentPane(
            modifier = Modifier.fillMaxHeight(),
            columnModifier = Modifier
                .verticalScroll(rememberScrollState()),
        ) {
        PreferenceGroupTitle(title = "WebDAV 服务器配置")

        SaltGroupedCard(modifier = Modifier.fillMaxWidth()) {
            PreferenceEntry(
                title = { Text("服务器地址") },
                description = webdavUrl.ifBlank { "未设置（例如 https://dav.jianguoyun.com/dav）" },
                icon = { Icon(Icons.Rounded.Link, null) },
                trailingContent = { SettingsChevron() },
                isEnabled = !isBusy,
                onClick = { showUrlDialog = true },
            )
            PreferenceEntry(
                title = { Text("账号") },
                description = webdavUsername.ifBlank { "未设置" },
                icon = { Icon(Icons.Rounded.Person, null) },
                trailingContent = { SettingsChevron() },
                isEnabled = !isBusy,
                onClick = { showUsernameDialog = true },
            )
            PreferenceEntry(
                title = { Text("密码") },
                description = if (hasPassword) "已加密保存" else "未设置",
                icon = { Icon(Icons.Rounded.Lock, null) },
                trailingContent = { SettingsChevron() },
                isEnabled = !isBusy,
                onClick = { showPasswordDialog = true },
            )
            WebDavAction(description = "验证服务器地址与账号权限") {
                OutlinedButton(onClick = ::testConnection, enabled = !isBusy) {
                    Icon(Icons.Rounded.CloudDone, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("测试连接")
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        PreferenceGroupTitle(title = "同步内容")

        SaltGroupedCard(modifier = Modifier.fillMaxWidth()) {
            SwitchPreference(
                title = { Text("歌曲歌单") },
                description = "喜欢歌曲与自建歌单。关闭后本机不上传也不接收，云端已有副本保留",
                icon = { Icon(Icons.Rounded.CloudSync, null) },
                isEnabled = !isBusy,
                checked = syncSongs,
                onCheckedChange = onSyncSongsChange,
            )
            SwitchPreference(
                title = { Text("国内与网络电台收藏") },
                description = "只同步收藏的电台 ID 与展示信息，不包含直播地址",
                icon = { Icon(Icons.Rounded.CloudSync, null) },
                isEnabled = !isBusy,
                checked = syncRadio,
                onCheckedChange = onSyncRadioChange,
            )
            SwitchPreference(
                title = { Text("收藏的在线歌单") },
                description = "只同步公开歌单的收藏入口与展示信息，不包含曲目明细和账号授权",
                icon = { Icon(Icons.Rounded.CloudSync, null) },
                isEnabled = !isBusy,
                checked = syncOnlinePlaylists,
                onCheckedChange = onSyncOnlinePlaylistsChange,
            )
            SwitchPreference(
                title = { Text("洛雪音源") },
                description = "导入的音源脚本与列表，脚本会原文上传到 WebDAV；默认关闭",
                icon = { Icon(Icons.Rounded.CloudSync, null) },
                isEnabled = !isBusy,
                checked = syncLxSources,
                onCheckedChange = { enabled ->
                    if (enabled) showLxSourcesConfirm = true else onSyncLxSourcesChange(false)
                },
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        PreferenceGroupTitle(title = "歌单自动同步")

        SaltGroupedCard(modifier = Modifier.fillMaxWidth()) {
            SwitchPreference(
                title = { Text("WebDAV 自动同步") },
                description = "开启后，启动、回到前台及已开启同步的内容发生变化时自动与另一端合并",
                icon = { Icon(Icons.Rounded.CloudSync, null) },
                isEnabled = !operating,
                checked = autoSync,
                onCheckedChange = { enabled ->
                    if (!enabled) {
                        onAutoSyncChange(false)
                    } else if (!isConfigured) {
                        showMessage("请先完整填写 WebDAV 地址、账号和密码")
                    } else {
                        onAutoSyncChange(true)
                        showMessage("已开启同步模式，正在同步...")
                    }
                },
            )
            WebDavAction(description = syncStatusText) {
                Button(onClick = ::triggerSync, enabled = !isBusy) {
                    if (syncStatus.phase == WebDavSyncPhase.SYNCING) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else {
                        Icon(Icons.Rounded.Sync, null, Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("立即同步")
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        PreferenceGroupTitle(title = "手动备份与恢复")

        SaltGroupedCard(modifier = Modifier.fillMaxWidth()) {
            SettingsListPreference(
                title = { Text("恢复方式") },
                icon = { Icon(Icons.Rounded.Backup, null) },
                selectedValue = resumeModeKey,
                values = listOf("append", "overwrite"),
                valueText = { if (it == "overwrite") "覆盖已有内容" else "追加到已有内容末尾" },
                onValueSelected = onResumeModeChange,
                isEnabled = !isBusy,
            )
            PreferenceEntry(
                title = { Text("立即备份到 WebDAV") },
                description = "把已开启同步的内容以并集上传，不删除远程已有条目",
                icon = { Icon(Icons.Rounded.CloudUpload, null) },
                isEnabled = !isBusy,
                onClick = {
                    if (!isConfigured) {
                        showMessage("请先完整填写 WebDAV 地址、账号和密码")
                        return@PreferenceEntry
                    }
                    operating = true
                    coroutineScope.launch {
                        try {
                            viewModel.backupToWebDav()
                                .onSuccess { summary ->
                                    val detail = buildList {
                                        add("歌单 ${summary.sheetsCount}")
                                        add("电台 ${summary.radioCount}")
                                        add("在线歌单 ${summary.onlinePlaylistsCount}")
                                        add("音源 ${summary.lxSourcesCount}")
                                    }.joinToString(" · ")
                                    val conflict = if (summary.conflictsCount > 0) {
                                        "（${summary.conflictsCount} 项冲突，已保留本机版本）"
                                    } else {
                                        ""
                                    }
                                    showMessage("备份成功：$detail$conflict")
                                }
                                .onFailure { err ->
                                    showMessage("备份失败：${err.message ?: "未知错误"}")
                                }
                        } finally {
                            operating = false
                        }
                    }
                },
            )
            PreferenceEntry(
                title = { Text("从 WebDAV 恢复") },
                description = "只恢复已开启同步且远端实际包含的内容",
                icon = { Icon(Icons.Rounded.CloudDownload, null) },
                isEnabled = !isBusy,
                onClick = {
                    if (!isConfigured) {
                        showMessage("请先完整填写 WebDAV 地址、账号和密码")
                        return@PreferenceEntry
                    }
                    if (restoreMode == RestoreMode.OVERWRITE) {
                        showOverwriteConfirm = true
                    } else {
                        triggerRestore(RestoreMode.APPEND)
                    }
                },
            )
        }

        Spacer(modifier = Modifier.height(96.dp))
    }
    }
}

@Composable
private fun WebDavAction(description: String, action: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        action()
    }
}

private fun formatTimestamp(ts: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ts))
