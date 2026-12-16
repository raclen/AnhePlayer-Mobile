package com.dd3boh.outertune.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import com.dd3boh.outertune.ui.component.AdaptiveGlassScreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.constants.LxActiveSourceIdKey
import com.dd3boh.outertune.constants.LxSourceListKey
import com.dd3boh.outertune.constants.LxSourceNameKey
import com.dd3boh.outertune.constants.LxSourceSelectionRevisionKey
import com.dd3boh.outertune.constants.LxSourceScriptKey
import com.dd3boh.outertune.constants.TopBarInsets
import com.dd3boh.outertune.source.lx.LxSourceInstaller
import com.dd3boh.outertune.source.lx.LxSourceItem
import com.dd3boh.outertune.source.lx.LxSourceSelection
import com.dd3boh.outertune.source.lx.LxSourceNameResolver
import com.dd3boh.outertune.source.lx.LxSourceRuntime
import com.dd3boh.outertune.source.lx.LxUpdateAlert
import com.dd3boh.outertune.source.lx.lxJson
import com.dd3boh.outertune.ui.component.PreferenceEntry
import com.dd3boh.outertune.ui.component.PreferenceGroupTitle
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.dialog.LxSourceUpdateDialog
import com.dd3boh.outertune.ui.dialog.LxSourceUpdatePrompt
import com.dd3boh.outertune.ui.dialog.TextFieldDialog
import com.dd3boh.outertune.ui.utils.backToMain
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.rememberPreference
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import java.util.UUID

private const val LEGACY_SOURCE_ID = LxSourceSelection.LEGACY_SOURCE_ID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LxSourceSettings(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
) {
    val context = LocalContext.current
    val snackbarHostState = LocalSnackbarHostState.current
    val coroutineScope = rememberCoroutineScope()

    val sourceListJson = rememberPreference(LxSourceListKey, "").value
    val activeSourceId = rememberPreference(LxActiveSourceIdKey, "").value
    val legacyScript = rememberPreference(LxSourceScriptKey, "").value
    val legacyName = rememberPreference(LxSourceNameKey, "").value

    var showUrlDialog by remember { mutableStateOf(false) }
    var isDownloading by remember { mutableStateOf(false) }
    val updateAlerts by LxSourceRuntime.updateAlerts.collectAsState()
    var inspectingUpdateAlert by remember { mutableStateOf<LxUpdateAlert?>(null) }
    var replacingTargetSource by remember { mutableStateOf<LxSourceItem?>(null) }

    val updateCheckSession = remember { Any() }
    DisposableEffect(updateCheckSession) {
        LxSourceRuntime.beginUpdateCheckSession(updateCheckSession)
        onDispose { LxSourceRuntime.endUpdateCheckSession(updateCheckSession) }
    }

    // 配置保存后才检查新音源；离开页面或配置再次变化时取消旧检查。
    LaunchedEffect(sourceListJson, activeSourceId, legacyScript) {
        LxSourceRuntime.checkActiveSourceUpdates(updateCheckSession)
    }

    // 内存反序列化多音源列表，兼容旧的单个音源自动迁移
    val sourceList = remember(sourceListJson, legacyScript, legacyName) {
        if (sourceListJson.isNotBlank()) {
            runCatching {
                lxJson.decodeFromString<List<LxSourceItem>>(sourceListJson)
            }.getOrDefault(emptyList())
        } else if (legacyScript.isNotBlank()) {
            val name = legacyName.takeIf { it.isNotBlank() }
                ?: LxSourceNameResolver.resolve(legacyScript)
            listOf(
                LxSourceItem(
                    id = LEGACY_SOURCE_ID,
                    name = name,
                    script = legacyScript,
                    version = LxSourceNameResolver.parseMeta(legacyScript).version,
                )
            )
        } else {
            emptyList()
        }
    }

    fun saveSelection(message: String, update: (List<LxSourceItem>, String) -> Pair<List<LxSourceItem>, String>) {
        // 先让正在进行的自动提升失去当前 selection ownership，再排队一次原子写入。
        LxSourceRuntime.beginManualSourceChange()
        coroutineScope.launch {
            try {
                context.dataStore.edit { settings ->
                    val (sources, activeId) = update(LxSourceSelection.readSources(settings), settings[LxActiveSourceIdKey].orEmpty())
                    val selected = sources.firstOrNull { it.id == activeId } ?: sources.firstOrNull()
                    settings[LxSourceListKey] = lxJson.encodeToString(sources)
                    settings[LxActiveSourceIdKey] = selected?.id.orEmpty()
                    settings[LxSourceScriptKey] = selected?.script.orEmpty()
                    settings[LxSourceNameKey] = selected?.name.orEmpty()
                    settings[LxSourceSelectionRevisionKey] = (settings[LxSourceSelectionRevisionKey] ?: 0L) + 1L
                }
                snackbarHostState.showSnackbar(message)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbarHostState.showSnackbar("音源设置保存失败，请重试")
            }
        }
    }

    // 首次迁移旧音源持久化：只在 edit 临界段确认仍没有多音源列表，避免覆盖并发导入。
    LaunchedEffect(sourceListJson, legacyScript, legacyName) {
        if (sourceListJson.isBlank() && sourceList.isNotEmpty()) {
            LxSourceRuntime.beginManualSourceChange()
            try {
                context.dataStore.edit { settings ->
                    if (!settings[LxSourceListKey].isNullOrBlank()) return@edit
                    val current = LxSourceSelection.readSources(settings)
                    val selected = current.firstOrNull { it.id == settings[LxActiveSourceIdKey] } ?: current.firstOrNull() ?: return@edit
                    settings[LxSourceListKey] = lxJson.encodeToString(current)
                    settings[LxActiveSourceIdKey] = selected.id
                    settings[LxSourceScriptKey] = selected.script
                    settings[LxSourceNameKey] = selected.name
                    settings[LxSourceSelectionRevisionKey] = (settings[LxSourceSelectionRevisionKey] ?: 0L) + 1L
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbarHostState.showSnackbar("音源迁移保存失败，请重试")
            }
        }
    }

    // 保存/追加新音源
    val addOrUpdateSource: (LxSourceItem) -> Unit = { newItem ->
        saveSelection("已导入并启用音源：${newItem.name}") { current, _ ->
            LxSourceSelection.upsertOrReplaceByBaseName(current, newItem) to newItem.id
        }
    }

    // 切换当前激活音源
    val switchActiveSource: (LxSourceItem) -> Unit = { item ->
        saveSelection("已切换为当前音源：${item.name}") { current, _ ->
            check(current.any { it.id == item.id }) { "音源已移除" }
            current to item.id
        }
    }

    // 删除音源
    val deleteSource: (LxSourceItem) -> Unit = { item ->
        LxSourceRuntime.clearSourceUpdateAlert(item.id)
        saveSelection("已移除音源：${item.name}") { current, activeId ->
            val updated = current.filter { it.id != item.id }
            val active = current.firstOrNull { it.id == activeId } ?: current.firstOrNull()
            val nextId = if (active?.id == item.id) updated.firstOrNull()?.id.orEmpty() else active?.id.orEmpty()
            updated to nextId
        }
    }

    val replaceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = replacingTargetSource
        replacingTargetSource = null
        if (uri != null && target != null) {
            coroutineScope.launch {
                val script = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
                if (script.isNullOrBlank()) {
                    snackbarHostState.showSnackbar("无法读取所选脚本文件")
                    return@launch
                }
                LxSourceRuntime.replaceSourceFromScript(
                    targetSourceId = target.id,
                    newScript = script,
                    hintUrlOrName = uri.lastPathSegment.orEmpty(),
                ).onSuccess { updated ->
                    snackbarHostState.showSnackbar("「${updated.name}」已替换为新版本")
                }.onFailure { err ->
                    snackbarHostState.showSnackbar("替换失败：${err.message ?: "未知错误"}")
                }
            }
        }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val script = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            if (!script.isNullOrBlank()) {
                val resolvedName = LxSourceNameResolver.resolve(script, uri.lastPathSegment.orEmpty())
                val meta = LxSourceNameResolver.parseMeta(script)
                val newItem = LxSourceItem(
                    id = UUID.randomUUID().toString(),
                    name = resolvedName,
                    script = script,
                    version = meta.version,
                )
                addOrUpdateSource(newItem)
            }
        }
    }

    AdaptiveGlassScreen(
        title = "洛雪音源",
        navController = navController,
        scrollBehavior = scrollBehavior,
    ) {
        SettingsContentPane(
            modifier = Modifier.fillMaxHeight(),
            columnModifier = Modifier
                .verticalScroll(rememberScrollState()),
        ) {
        PreferenceGroupTitle(title = "导入音源")

        SaltGroupedCard(modifier = Modifier.fillMaxWidth()) {
            PreferenceEntry(
                title = { Text("导入本地音源脚本") },
                description = "选择本地 .js 脚本，名称将自动与检测页面保持一致",
                icon = { Icon(Icons.Rounded.AudioFile, null) },
                onClick = { launcher.launch(arrayOf("application/javascript", "text/javascript", "text/plain", "*/*")) },
            )
            PreferenceEntry(
                title = { Text("从在线链接导入") },
                description = if (isDownloading) "正在下载音源脚本…" else "粘贴指向 .js 音源脚本的 http/https 链接",
                icon = { Icon(Icons.Rounded.Link, null) },
                onClick = { if (!isDownloading) showUrlDialog = true },
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        PreferenceGroupTitle(title = "已导入音源 (${sourceList.size})")

        if (sourceList.isEmpty()) {
            SaltGroupedCard(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "尚未导入音源，请通过上方入口导入本地或在线音源脚本",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            SaltGroupedCard(modifier = Modifier.fillMaxWidth()) {
                sourceList.forEachIndexed { index, item ->
                    val isActive = item.id == activeSourceId || (activeSourceId.isBlank() && index == 0)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { if (!isActive) switchActiveSource(item) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )

                                if (isActive) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(12.dp),
                                    ) {
                                        Text(
                                            text = "使用中",
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                            }

                            if (!item.version.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "版本：v${item.version.removePrefix("v").removePrefix("V")}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        updateAlerts[item.id]?.let { alert ->
                            IconButton(
                                onClick = {
                                    LxSourceRuntime.dismissUpdatePrompt(alert.sourceId)
                                    inspectingUpdateAlert = alert
                                },
                            ) {
                                Icon(
                                    Icons.Rounded.NewReleases,
                                    contentDescription = "发现更新",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                replacingTargetSource = item
                                replaceLauncher.launch(arrayOf("application/javascript", "text/javascript", "text/plain", "*/*"))
                            },
                        ) {
                            Icon(
                                Icons.Rounded.UploadFile,
                                contentDescription = "替换脚本",
                                modifier = Modifier.size(20.dp),
                            )
                        }

                        // 切换按钮
                        if (!isActive) {
                            FilledTonalButton(
                                onClick = { switchActiveSource(item) },
                                modifier = Modifier.height(34.dp),
                                contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                            ) {
                                Icon(
                                    Icons.Rounded.SwapHoriz,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("切换", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        // 删除按钮
                        IconButton(
                            onClick = { deleteSource(item) },
                        ) {
                            Icon(
                                Icons.Rounded.Delete,
                                contentDescription = "删除",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    if (index < sourceList.size - 1) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
        PreferenceGroupTitle(title = "音质偏好")

        SaltGroupedCard(modifier = Modifier.fillMaxWidth()) {
            AudioQualityPreferences(includeKugou = false)
        }
    }
    }

    if (showUrlDialog) {
        TextFieldDialog(
            icon = { Icon(Icons.Rounded.Link, null) },
            title = { Text("从在线链接导入") },
            placeholder = { Text("https://example.com/lx-source.js") },
            keyboardType = KeyboardType.Uri,
            isInputValid = { it.isNotBlank() },
            onDone = { url ->
                coroutineScope.launch {
                    isDownloading = true
                    LxSourceInstaller.download(url)
                        .onSuccess { imported ->
                            val newItem = LxSourceItem(
                                id = UUID.randomUUID().toString(),
                                name = imported.name,
                                script = imported.script,
                                version = imported.version,
                                url = imported.url,
                            )
                            addOrUpdateSource(newItem)
                        }
                        .onFailure { error ->
                            snackbarHostState.showSnackbar("导入失败：${error.message ?: "未知错误"}")
                        }
                    isDownloading = false
                }
            },
            onDismiss = { showUrlDialog = false },
        )
    }

    // 弹框在页面内稳定挂载，不依赖 Activity 主窗口焦点或前后台切换。
    LxSourceUpdatePrompt(
        canShow = inspectingUpdateAlert == null && !showUrlDialog && !isDownloading && replacingTargetSource == null,
    )

    inspectingUpdateAlert?.let { alert ->
        LxSourceUpdateDialog(
            alert = alert,
            onDismiss = { inspectingUpdateAlert = null },
        )
    }
}
