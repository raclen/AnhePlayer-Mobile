package com.dd3boh.outertune.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dd3boh.outertune.source.subsonic.SubsonicAuthMode
import com.dd3boh.outertune.source.subsonic.SubsonicClient
import com.dd3boh.outertune.source.subsonic.SubsonicServerAccount
import com.dd3boh.outertune.source.subsonic.SubsonicServerStore
import com.dd3boh.outertune.ui.component.AdaptiveGlassScreen
import com.dd3boh.outertune.ui.component.PreferenceGroupTitle
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun SubsonicServersSettingsScreen(
    navController: NavController,
    scrollBehavior: androidx.compose.material3.TopAppBarScrollBehavior,
    serverStore: SubsonicServerStore,
) {
    val servers by serverStore.servers.collectAsState()
    var editing by remember { mutableStateOf<SubsonicServerAccount?>(null) }
    var showNewServer by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<SubsonicServerAccount?>(null) }

    AdaptiveGlassScreen(
        title = "音乐服务器",
        navController = navController,
        scrollBehavior = scrollBehavior,
    ) {
        SettingsContentPane(
            modifier = Modifier.fillMaxHeight(),
            columnModifier = Modifier.verticalScroll(rememberScrollState()),
        ) {
            PreferenceGroupTitle(title = "已连接服务器")
            if (servers.isEmpty()) {
                SaltGroupedCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "添加 Navidrome、Airsonic 或其他 Subsonic 兼容服务器后，它的曲库会按服务器名称出现在左侧菜单。",
                        modifier = Modifier.padding(18.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                servers.forEach { server ->
                    SaltGroupedCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Dns, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(server.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = listOf(server.serverType.ifBlank { "Subsonic" }, server.baseUrl)
                                        .joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                )
                            }
                            IconButton(onClick = { editing = server }) {
                                Icon(Icons.Rounded.Edit, contentDescription = "编辑 ${server.name}")
                            }
                            IconButton(onClick = { removing = server }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除 ${server.name}")
                            }
                        }
                    }
                }
            }

            Button(
                onClick = { showNewServer = true },
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null)
                Text("添加服务器", modifier = Modifier.padding(start = 8.dp))
            }
        }
    }

    if (showNewServer || editing != null) {
        SubsonicServerEditorDialog(
            existing = editing,
            onDismiss = { showNewServer = false; editing = null },
            onSave = { server ->
                serverStore.save(server)
                showNewServer = false
                editing = null
            },
        )
    }

    removing?.let { server ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("删除服务器？") },
            text = { Text("“${server.name}”将从 APP 移除。服务器上的音乐不会被删除。") },
            confirmButton = {
                TextButton(onClick = { serverStore.remove(server.id); removing = null }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("取消") } },
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun SubsonicServerEditorDialog(
    existing: SubsonicServerAccount?,
    onDismiss: () -> Unit,
    onSave: (SubsonicServerAccount) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var baseUrl by remember(existing?.id) { mutableStateOf(existing?.baseUrl.orEmpty()) }
    var username by remember(existing?.id) { mutableStateOf(existing?.username.orEmpty()) }
    var secret by remember(existing?.id) { mutableStateOf("") }
    var authMode by remember(existing?.id) { mutableStateOf(existing?.authMode ?: SubsonicAuthMode.TOKEN) }
    var revealSecret by remember(existing?.id) { mutableStateOf(false) }
    var busy by remember(existing?.id) { mutableStateOf(false) }
    var message by remember(existing?.id) { mutableStateOf("") }
    var testedSignature by remember(existing?.id) { mutableStateOf<String?>(null) }
    var testedServer by remember(existing?.id) { mutableStateOf<SubsonicServerAccount?>(null) }

    fun signature(account: SubsonicServerAccount) =
        listOf(account.name, account.baseUrl, account.username, account.secret, account.authMode.name).joinToString("\u0000")

    fun accountForUse(): SubsonicServerAccount? {
        val credential = secret.ifBlank { existing?.secret.orEmpty() }
        if (name.isBlank() || baseUrl.isBlank() || credential.isBlank()) {
            message = "请填写名称、服务器地址和密码或 API key"
            return null
        }
        if (authMode == SubsonicAuthMode.TOKEN && username.isBlank()) {
            message = "密码认证需要填写用户名"
            return null
        }
        if (!baseUrl.trim().startsWith("http://", true) && !baseUrl.trim().startsWith("https://", true)) {
            message = "服务器地址请以 http:// 或 https:// 开头"
            return null
        }
        return (existing ?: SubsonicServerAccount(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            baseUrl = baseUrl.trim(),
            username = username.trim(),
            secret = credential,
        )).copy(
            name = name.trim(),
            baseUrl = baseUrl.trim().trimEnd('/'),
            username = username.trim(),
            secret = credential,
            authMode = authMode,
        )
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (existing == null) "添加音乐服务器" else "编辑音乐服务器") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; testedSignature = null },
                    label = { Text("名称") },
                    placeholder = { Text("家里的 Navidrome") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it; testedSignature = null },
                    label = { Text("服务器地址") },
                    placeholder = { Text("https://music.example.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = authMode == SubsonicAuthMode.TOKEN,
                        onClick = { authMode = SubsonicAuthMode.TOKEN; testedSignature = null },
                        label = { Text("用户名 + 密码") },
                    )
                    FilterChip(
                        selected = authMode == SubsonicAuthMode.API_KEY,
                        onClick = { authMode = SubsonicAuthMode.API_KEY; testedSignature = null },
                        label = { Text("API key") },
                    )
                }
                if (authMode == SubsonicAuthMode.TOKEN || existing?.username?.isNotBlank() == true) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it; testedSignature = null },
                        label = { Text("用户名") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it; testedSignature = null },
                    label = { Text(if (authMode == SubsonicAuthMode.API_KEY) "API key" else "密码") },
                    placeholder = { if (existing != null) Text("留空以保持已保存的凭据") },
                    singleLine = true,
                    visualTransformation = if (revealSecret) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { revealSecret = !revealSecret }) {
                            Icon(
                                if (revealSecret) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (revealSecret) "隐藏凭据" else "显示凭据",
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "连接信息在本机加密保存。服务器里的歌曲可浏览、搜索和播放；下载能力由服务器权限决定。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (message.isNotBlank()) {
                    Text(message, color = if (testedSignature == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && testedSignature != null,
                onClick = {
                    val account = testedServer ?: return@Button
                    onSave(account)
                },
            ) { Text("保存") }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
                OutlinedButton(
                    enabled = !busy,
                    onClick = {
                        val account = accountForUse() ?: return@OutlinedButton
                        busy = true
                        message = "正在测试连接…"
                        scope.launch {
                            val outcome = withContext(Dispatchers.IO) {
                                runCatching {
                                    val info = SubsonicClient(account).ping()
                                    account.copy(
                                        serverType = info.serverType,
                                        serverVersion = info.serverVersion,
                                        apiVersion = info.apiVersion,
                                        openSubsonic = info.openSubsonic,
                                        extensions = info.extensions,
                                    )
                                }
                            }
                            busy = false
                            outcome.onSuccess { connected ->
                                testedServer = connected
                                testedSignature = signature(account)
                                message = "连接成功：${connected.serverType.ifBlank { "Subsonic 服务器" }}"
                            }.onFailure {
                                testedServer = null
                                testedSignature = null
                                message = "连接失败，请检查地址、认证方式和服务器是否可访问。"
                            }
                        }
                    },
                ) { Text(if (busy) "测试中…" else "测试连接") }
            }
        },
    )
}
