package com.dd3boh.outertune.ui.screens.online

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.LocalSnackbarHostState
import com.dd3boh.outertune.ui.dialog.StandardDialogProperties
import com.dd3boh.outertune.ui.dialog.standardDialogModifier
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSecondaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSectionTitle
import com.dd3boh.outertune.ui.theme.SaltSoftHeroCard
import com.dd3boh.outertune.ui.utils.LandscapeDetailSplit
import com.dd3boh.outertune.ui.utils.accountPlaylistRoute
import com.dd3boh.outertune.ui.utils.isLandscapeTwoPane
import com.dd3boh.outertune.viewmodels.QishuiLoginState
import com.dd3boh.outertune.viewmodels.QishuiMusicState
import com.dd3boh.outertune.viewmodels.QishuiMusicTab
import com.dd3boh.outertune.viewmodels.QishuiMusicViewModel
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QishuiMusicScreen(
    navController: NavController,
    viewModel: QishuiMusicViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val login by viewModel.loginState.collectAsState()
    var method by rememberSaveable { mutableStateOf(0) }
    // 手机号与验证码只存在页面内存，不进入 SavedStateHandle、DataStore 或搜索历史。
    var mobile by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var logoutOpen by remember { mutableStateOf(false) }
    val signedIn = state.profile != null
    val snackbar = LocalSnackbarHostState.current
    val scope = rememberCoroutineScope()
    val insets = LocalPlayerAwareWindowInsets.current.asPaddingValues()
    val layoutDirection = LocalLayoutDirection.current
    val padding = PaddingValues(
        start = insets.calculateStartPadding(layoutDirection) + 16.dp,
        end = insets.calculateEndPadding(layoutDirection) + 16.dp,
        top = insets.calculateTopPadding() + 8.dp,
        bottom = insets.calculateBottomPadding() + 24.dp,
    )
    val listState = rememberLazyListState()

    DisposableEffect(Unit) {
        onDispose { viewModel.cancelLogin() }
    }
    LaunchedEffect(state.accountScope) {
        // 登录、换号和退出都不保留上一次输入的手机号与验证码。
        mobile = ""
        code = ""
    }

    val accountHeader: @Composable () -> Unit = {
        val profile = state.profile
        when {
            state.restoring -> QishuiRestoringCard()
            profile == null -> QishuiLoginCard(
                login = login,
                method = method,
                onMethodChange = { viewModel.cancelLogin(); method = it },
                mobile = mobile,
                onMobileChange = { mobile = it },
                code = code,
                onCodeChange = { code = it },
                onCreateQr = viewModel::createQr,
                onSendSms = { viewModel.sendSms(mobile) },
                onLoginSms = { viewModel.loginSms(mobile, code) },
                onCancel = viewModel::cancelLogin,
            )
            else -> SaltZoneAccountPillBar(
                nickname = profile.nickname.ifBlank { "汽水音乐账号" },
                avatarUrl = profile.avatarUrl,
                badgeText = if (profile.isVip) "会员" else "已登录",
                onPillClick = {
                    val hint = buildString {
                        if (profile.douyinId.isNotBlank()) append("抖音号 ${profile.douyinId} · ")
                        append("账号凭据已在本机加密保存")
                    }
                    scope.launch { snackbar.showSnackbar(hint) }
                },
                onRefresh = viewModel::refresh,
                onLogout = { logoutOpen = true },
                refreshEnabled = !state.loading && !state.signingOut,
                logoutEnabled = !state.signingOut,
            )
        }
    }

    val accountSummaryHero: @Composable () -> Unit = {
        val profile = state.profile
        if (profile != null) {
            SaltSoftHeroCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "汽水音乐账号歌单",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            if (profile.douyinId.isNotBlank()) {
                                Text(
                                    text = "抖音号 ${profile.douyinId}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "账号凭据使用系统密钥库加密保存在本机。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    val listContent: @Composable (PaddingValues, Boolean) -> Unit = { listPadding, includeHeader ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = listPadding,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (includeHeader) {
                item("account") { accountHeader() }
            }
            if (signedIn) {
                item("tabs") {
                    SaltZonePillTabs(
                        items = QishuiMusicTab.entries,
                        selected = state.tab,
                        label = { it.label },
                        onSelect = viewModel::select,
                    )
                }
                if (state.loading) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                state.error?.let { error ->
                    item("error") { MusicZoneErrorRow(error, viewModel::retry) }
                }
                if (state.playlists.isNotEmpty()) {
                    item("playlists_heading") {
                        SaltSectionTitle(
                            title = "${state.tab.label} (${state.playlists.size})",
                            modifier = Modifier.padding(top = 2.dp, bottom = 0.dp),
                        )
                    }
                }
                if (!state.loading && state.error == null && state.playlists.isEmpty()) {
                    item("empty") {
                        MusicZoneEmptyCard(
                            if (state.tab == QishuiMusicTab.CREATED) "还没有创建歌单" else "还没有收藏歌单"
                        )
                    }
                }
                items(state.playlists, key = { it.id }) { playlist ->
                    MusicZonePlaylistRow(playlist) {
                        state.accountScope?.let { navController.navigate(accountPlaylistRoute(playlist, it)) }
                    }
                }
                item("note") {
                    SaltGroupedCard {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "登录只读取账号资料与创建、收藏的歌单；汽水歌曲播放仍按洛雪音源解析，不解锁会员音频。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (isLandscapeTwoPane() && signedIn) {
            LandscapeDetailSplit(
                insetsPadding = insets,
                leftWeight = 0.38f,
                leftContent = {
                    Column(
                        Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        accountHeader()
                        accountSummaryHero()
                    }
                },
                rightContent = { listPadding -> listContent(listPadding, false) },
            )
        } else {
            listContent(padding, true)
        }
    }

    if (logoutOpen) AlertDialog(
        modifier = Modifier.standardDialogModifier(),
        properties = StandardDialogProperties,
        shape = AppShapes.Large,
        containerColor = AppStyle.surfaces.sheetBackground,
        tonalElevation = 0.dp,
        onDismissRequest = { logoutOpen = false },
        title = { Text("退出汽水账号？") },
        text = { Text("退出后本机不再显示该账号的资料和歌单，汽水歌曲搜索不受影响。") },
        confirmButton = {
            TextButton(
                onClick = { logoutOpen = false; viewModel.logout() },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("退出账号") }
        },
        dismissButton = { TextButton(onClick = { logoutOpen = false }) { Text("取消") } },
    )
}

@Composable
private fun QishuiRestoringCard() {
    SaltSoftHeroCard {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("汽水音乐", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("正在读取本地加密会话…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QishuiLoginCard(
    login: QishuiLoginState,
    method: Int,
    onMethodChange: (Int) -> Unit,
    mobile: String,
    onMobileChange: (String) -> Unit,
    code: String,
    onCodeChange: (String) -> Unit,
    onCreateQr: () -> Unit,
    onSendSms: () -> Unit,
    onLoginSms: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val surfaces = AppStyle.surfaces
    val smsMode = method == 1

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SaltSoftHeroCard {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.primary.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "登录汽水音乐",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "同步个人资料与创建、收藏的歌单",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = "登录后可查看当前账号的私人资料、创建和收藏的歌单。登录不会解锁会员音频，播放仍使用你导入的洛雪音源。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    lineHeight = 20.sp,
                )
            }
        }

        SaltGroupedCard {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Salt 胶囊分段切换登录方式
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = colors.surfaceContainerLow,
                    border = AppStyle.hairlineBorder,
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf("扫码登录", "手机号登录").forEachIndexed { index, label ->
                            val selected = method == index
                            Surface(
                                onClick = { if (method != index) onMethodChange(index) },
                                modifier = Modifier.weight(1f).height(36.dp),
                                shape = RoundedCornerShape(11.dp),
                                color = if (selected) surfaces.cardBackground else Color.Transparent,
                                border = if (selected) AppStyle.hairlineBorder else null,
                                shadowElevation = 0.dp,
                                tonalElevation = 0.dp,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = label,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) colors.primary else colors.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                if (!smsMode) {
                    if (login.qr == null) {
                        QishuiQrPlaceholder()
                        SaltPrimaryActionButton(
                            onClick = onCreateQr,
                            enabled = !login.busy && !login.polling,
                            modifier = Modifier.fillMaxWidth(),
                            height = 42.dp,
                        ) { Text(if (login.busy) "请稍候…" else "生成登录二维码") }
                    } else {
                        QishuiQrImage(login.qr.scanUrl, login.qr.qrcodeBase64)
                        Text(
                            "打开抖音 App 使用扫一扫，按页面提示同意「汽水音乐车载版」授权即可登录。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SaltSecondaryActionButton(
                                onClick = onCreateQr,
                                enabled = !login.busy,
                                modifier = Modifier.weight(1f),
                                height = 40.dp,
                            ) { Text("重新生成") }
                            SaltSecondaryActionButton(
                                onClick = onCancel,
                                modifier = Modifier.weight(1f),
                                height = 40.dp,
                            ) { Text("取消扫码") }
                        }
                    }
                } else {
                    val fieldColors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surfaceContainerLow,
                        unfocusedContainerColor = colors.surfaceContainerLow,
                        unfocusedBorderColor = surfaces.hairlineColor,
                        focusedBorderColor = colors.primary,
                    )
                    OutlinedTextField(
                        value = mobile,
                        onValueChange = { onMobileChange(it.filter { char -> char in '0'..'9' }.take(11)) },
                        label = { Text("11 位手机号") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.PhoneAndroid, null) },
                        supportingText = { Text("手机号仅保留在当前页面，不写入日志或备份") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        enabled = !login.busy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                    )
                    OutlinedTextField(
                        value = code,
                        onValueChange = { onCodeChange(it.filter { char -> char in '0'..'9' }.take(6)) },
                        label = { Text("短信验证码") },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Rounded.Key, null) },
                        supportingText = { Text("输入收到的 6 位验证码") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        visualTransformation = PasswordVisualTransformation(),
                        enabled = !login.busy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SaltSecondaryActionButton(
                            onClick = onSendSms,
                            enabled = mobile.matches(Regex("1[0-9]{10}")) && !login.busy && login.cooldown == 0,
                            modifier = Modifier.weight(1f),
                            height = 42.dp,
                        ) { Text(if (login.cooldown > 0) "${login.cooldown} 秒后重发" else "发送验证码") }
                        SaltPrimaryActionButton(
                            onClick = onLoginSms,
                            enabled = mobile.matches(Regex("1[0-9]{10}")) && code.matches(Regex("[0-9]{6}")) && !login.busy,
                            modifier = Modifier.weight(1f),
                            height = 42.dp,
                        ) { Text("验证并登录") }
                    }
                }

                if (login.busy || login.polling) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                if (login.message.isNotBlank()) {
                    Text(login.message, style = MaterialTheme.typography.bodySmall)
                }
                login.error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Rounded.Lock,
                        null,
                        Modifier.size(14.dp),
                        tint = colors.onSurfaceVariant,
                    )
                    Text(
                        "账号凭据使用系统密钥库加密保存在本机。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun QishuiQrPlaceholder() {
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 152.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = AppShapes.Medium,
        border = AppStyle.hairlineBorder,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(
            Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                Icons.Rounded.QrCode2,
                null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(56.dp),
            )
            Text(
                "生成二维码后开始扫码",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun QishuiQrImage(content: String, qrcodeBase64: String? = null) {
    val image by produceState<QishuiQrImageState>(QishuiQrImageState(), content, qrcodeBase64) {
        value = withContext(Dispatchers.Default) {
            try {
                // 优先展示上游官方二维码 PNG：车机 OpenSDK 与官方客户端同口径，识别率最高。
                val upstream = qrcodeBase64?.let { raw ->
                    runCatching {
                        val bytes = android.util.Base64.decode(raw, android.util.Base64.DEFAULT)
                        android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }.getOrNull()
                }
                if (upstream != null) {
                    QishuiQrImageState(bitmap = upstream.asImageBitmap())
                } else {
                    val matrix = QRCodeWriter().encode(
                        content,
                        BarcodeFormat.QR_CODE,
                        360,
                        360,
                        mapOf(EncodeHintType.CHARACTER_SET to "UTF-8", EncodeHintType.MARGIN to 2),
                    )
                    val pixels = IntArray(matrix.width * matrix.height) { index ->
                        if (matrix[index % matrix.width, index / matrix.width]) android.graphics.Color.BLACK
                        else android.graphics.Color.WHITE
                    }
                    QishuiQrImageState(
                        bitmap = Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
                            .asImageBitmap(),
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                QishuiQrImageState(error = "二维码生成失败，请重新生成。")
            }
        }
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // 扫码需要稳定黑白对比，只有二维码区域固定白底，不覆盖应用主题。
        Surface(
            color = Color.White,
            shape = AppShapes.Medium,
            border = AppStyle.hairlineBorder,
            modifier = Modifier.widthIn(max = 248.dp).fillMaxWidth().aspectRatio(1f),
        ) {
            image.bitmap?.let {
                Image(it, contentDescription = "汽水登录二维码", modifier = Modifier.fillMaxSize().padding(12.dp))
            } ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (image.error == null) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        }
    }
    image.error?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
}

private data class QishuiQrImageState(val bitmap: ImageBitmap? = null, val error: String? = null)
