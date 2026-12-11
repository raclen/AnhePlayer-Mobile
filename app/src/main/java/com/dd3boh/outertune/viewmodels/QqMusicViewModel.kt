package com.dd3boh.outertune.viewmodels

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxPlaylistInfo
import com.dd3boh.outertune.source.lx.toMediaMetadata
import com.dd3boh.outertune.source.qq.QqAccountApi
import com.dd3boh.outertune.source.qq.QqAccountStore
import com.dd3boh.outertune.source.qq.QqLoginExpired
import com.dd3boh.outertune.source.qq.QqProfile
import com.dd3boh.outertune.source.qq.QqQrKind
import com.dd3boh.outertune.source.qq.QqQrLoginApi
import com.dd3boh.outertune.source.qq.QqQrStatus
import com.dd3boh.outertune.source.qq.QqQrWebContinuation
import com.dd3boh.outertune.source.qq.qqWebLogin
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

internal enum class QqMusicTab(val label: String) {
    RECOMMEND("猜你喜欢"), CREATED("我创建的"), COLLECTED("我收藏的"),
}

internal data class QqMusicState(
    val restoring: Boolean = true,
    val profile: QqProfile? = null,
    val accountScope: String? = null,
    val tab: QqMusicTab = QqMusicTab.RECOMMEND,
    val songs: List<MediaMetadata> = emptyList(),
    val playlists: List<LxPlaylistInfo> = emptyList(),
    val nextOffset: Int? = null,
    val loading: Boolean = false,
    val signingOut: Boolean = false,
    val error: String? = null,
)

internal data class QqQrUiState(
    val kind: QqQrKind? = null,
    val isLoading: Boolean = false,
    val qrBitmap: Bitmap? = null,
    val statusText: String = "正在生成登录二维码…",
    val isExpired: Boolean = false,
    val isSuccess: Boolean = false,
    val error: String? = null,
    val webContinuation: QqQrWebContinuation? = null,
)

@HiltViewModel
internal class QqMusicViewModel @Inject constructor(application: Application) : AndroidViewModel(application) {
    private val account = QqAccountStore.getInstance(application)
    private val mutableState = MutableStateFlow(QqMusicState())
    val state = mutableState.asStateFlow()
    private var loadJob: Job? = null
    private var qrJob: Job? = null
    private var lastAttemptOffset = 0
    private val mutableQrState = MutableStateFlow(QqQrUiState())
    val qrState = mutableQrState.asStateFlow()

    init {
        viewModelScope.launch {
            account.awaitSession()
            account.session.collect { session ->
                val previous = state.value
                if (!previous.restoring && previous.accountScope == session?.scopeId) return@collect
                loadJob?.cancel()
                mutableState.value = QqMusicState(
                    restoring = false,
                    profile = session?.profile,
                    accountScope = session?.scopeId,
                    tab = previous.tab,
                    signingOut = previous.signingOut,
                )
                if (session != null) load(0)
            }
        }
    }

    fun select(tab: QqMusicTab) {
        if (state.value.tab == tab) return
        loadJob?.cancel()
        mutableState.update { it.copy(tab = tab, songs = emptyList(), playlists = emptyList(), nextOffset = null, error = null) }
        load(0)
    }

    fun refresh() = load(0)

    fun retry() = load(lastAttemptOffset)

    fun loadMore() {
        val state = state.value
        if (!state.loading && state.error == null) state.nextOffset?.let(::load)
    }

    private fun load(offset: Int) {
        val session = account.session.value ?: return
        val before = state.value
        if (session.scopeId != before.accountScope || before.signingOut) return
        loadJob?.cancel()
        lastAttemptOffset = offset
        mutableState.update { it.copy(loading = true, error = null) }
        loadJob = viewModelScope.launch {
            try {
                if (before.tab == QqMusicTab.RECOMMEND) {
                    val songs = QqAccountApi.recommendations(session).getOrThrow().map { it.toMediaMetadata() }
                    ensureActive()
                    if (account.session.value !== session) return@launch
                    mutableState.update { it.copy(songs = songs, loading = false) }
                } else {
                    val page = QqAccountApi.playlists(session, before.tab == QqMusicTab.COLLECTED, offset).getOrThrow()
                    ensureActive()
                    if (account.session.value !== session) return@launch
                    val items = if (offset == 0) page.items else (before.playlists + page.items).distinctBy { it.id }
                    mutableState.update { it.copy(playlists = items, nextOffset = page.nextOffset, loading = false) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: QqLoginExpired) {
                account.logout(expected = session)
            } catch (e: Exception) {
                mutableState.update { it.copy(loading = false, error = e.message ?: "加载 QQ 音乐失败，请重试") }
            }
        }
    }

    fun startQrLogin(kind: QqQrKind) {
        qrJob?.cancel()
        qrJob = viewModelScope.launch {
            mutableQrState.value = QqQrUiState(
                kind = kind,
                isLoading = true,
                statusText = "正在生成${kind.label}扫码二维码…",
            )
            val ticket = QqQrLoginApi.create(kind).getOrElse { error ->
                mutableQrState.value = QqQrUiState(
                    kind = kind,
                    statusText = "二维码生成失败",
                    error = error.message ?: "生成登录二维码失败，请刷新重试",
                )
                return@launch
            }
            val bitmap = withContext(Dispatchers.Default) { decodeQrBitmap(ticket.imageBytes, kind) }
            if (bitmap == null) {
                mutableQrState.value = QqQrUiState(
                    kind = kind,
                    statusText = "二维码解析失败",
                    error = "二维码图片解析失败，请刷新重试",
                )
                return@launch
            }
            mutableQrState.value = QqQrUiState(
                kind = kind,
                qrBitmap = bitmap,
                statusText = kind.scanHint,
            )

            var failures = 0
            val deadline = System.currentTimeMillis() + 180_000
            while (System.currentTimeMillis() < deadline) {
                delay(2_000)
                val result = QqQrLoginApi.check(ticket)
                if (result.isFailure) {
                    failures++
                    if (failures >= 5) {
                        failQrLogin("状态查询失败", result.exceptionOrNull()?.message ?: "查询扫码状态失败，请刷新重试")
                        return@launch
                    }
                    mutableQrState.update { it.copy(statusText = "状态查询失败，正在重试（$failures/5）") }
                    continue
                }
                failures = 0
                when (val status = result.getOrThrow()) {
                    QqQrStatus.Waiting -> mutableQrState.update { it.copy(statusText = "等待扫码") }
                    QqQrStatus.Scanned -> mutableQrState.update { it.copy(statusText = "已扫码，请在手机上确认") }
                    QqQrStatus.Expired -> {
                        mutableQrState.update { it.copy(isExpired = true, statusText = "二维码已过期，请点击刷新") }
                        return@launch
                    }
                    is QqQrStatus.Failed -> {
                        failQrLogin("登录失败", status.message)
                        return@launch
                    }
                    is QqQrStatus.ContinueInWeb -> {
                        mutableQrState.update {
                            it.copy(qrBitmap = null, webContinuation = status.continuation,
                                statusText = "QQ 扫码已确认，请继续完成下方官方授权")
                        }
                        return@launch
                    }
                    is QqQrStatus.Success -> {
                        mutableQrState.update { it.copy(statusText = "授权成功，正在同步账号…") }
                        val error = account.signIn(status.cookie)
                        if (error != null) {
                            failQrLogin("账号验证失败", error)
                        } else {
                            mutableQrState.update { it.copy(isSuccess = true, statusText = "登录成功") }
                        }
                        return@launch
                    }
                }
            }
            mutableQrState.update { it.copy(isExpired = true, statusText = "扫码超时，请刷新二维码") }
        }
    }

    private fun failQrLogin(statusText: String, error: String) {
        mutableQrState.update { it.copy(qrBitmap = null, statusText = statusText, error = error) }
    }

    fun stopQrLogin() {
        qrJob?.cancel()
        qrJob = null
        // 关闭登录页或切换页签后及时释放二维码位图。
        mutableQrState.value = QqQrUiState()
    }

    fun refreshQr() {
        mutableQrState.value.kind?.let(::startQrLogin)
    }

    private fun decodeQrBitmap(bytes: ByteArray, kind: QqQrKind): Bitmap? {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        if (bitmap.width >= 240) return bitmap
        val factor = if (kind == QqQrKind.QQ) 8 else 3
        val scaled = Bitmap.createScaledBitmap(
            bitmap,
            bitmap.width * factor,
            bitmap.height * factor,
            kind == QqQrKind.WECHAT,
        )
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    private val QqQrKind.label: String
        get() = if (this == QqQrKind.QQ) "QQ" else "微信"

    private val QqQrKind.scanHint: String
        get() = if (this == QqQrKind.QQ) "请使用手机 QQ 扫一扫" else "请使用微信扫一扫"

    suspend fun signIn(cookie: String) = account.signIn(cookie)

    fun logout() {
        if (state.value.signingOut) return
        mutableState.update { it.copy(signingOut = true) }
        loadJob?.cancel()
        viewModelScope.launch {
            account.logout()
            try {
                qqWebLogin.clear()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 网页组件不可用时也保留本地退出结果。
            } finally {
                mutableState.update { it.copy(signingOut = false) }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        qrJob?.cancel()
        loadJob?.cancel()
    }
}
