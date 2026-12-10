package com.dd3boh.outertune.viewmodels

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.source.lx.LxPlaylistInfo
import com.dd3boh.outertune.source.netease.NeteaseAccountProfile
import com.dd3boh.outertune.source.netease.NeteaseAccountStore
import com.dd3boh.outertune.source.netease.NeteaseApi
import com.dd3boh.outertune.source.netease.NeteaseLoginExpired
import com.dd3boh.outertune.source.netease.NeteaseRadarResult
import com.dd3boh.outertune.source.netease.NeteaseSession
import com.dd3boh.outertune.source.netease.NeteaseSongItem
import com.dd3boh.outertune.source.netease.QrLoginStatus
import com.dd3boh.outertune.source.netease.neteaseWebLogin
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

enum class NeteaseTab(val title: String) {
    RADAR("私人雷达"),
    DAILY("每日推荐"),
    PLAYLISTS("我的歌单")
}

data class QrUiState(
    val isLoading: Boolean = false,
    val unikey: String? = null,
    val qrBitmap: Bitmap? = null,
    val statusText: String = "正在生成登录二维码…",
    val isExpired: Boolean = false,
    val isSuccess: Boolean = false,
    val error: String? = null
)

data class NeteaseRecommendUiState(
    val profile: NeteaseAccountProfile? = null,
    val accountScope: String? = null,
    val currentTab: NeteaseTab = NeteaseTab.RADAR,
    val isLoading: Boolean = false,
    val error: String? = null,
    val radarResult: NeteaseRadarResult = NeteaseRadarResult(),
    val dailySongs: List<NeteaseSongItem> = emptyList(),
    val playlists: List<LxPlaylistInfo> = emptyList(),
    val playlistNextOffset: Int? = null,
    val playlistPageError: String? = null,
    val isLoginDialogOpen: Boolean = false,
    val signingOut: Boolean = false,
    val qrState: QrUiState = QrUiState()
)

@HiltViewModel
class NeteaseRecommendViewModel @Inject constructor(
    application: Application
) : AndroidViewModel(application) {
    private val accountStore = NeteaseAccountStore.getInstance(application)

    private val _uiState = MutableStateFlow(NeteaseRecommendUiState())
    val uiState: StateFlow<NeteaseRecommendUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var qrPollingJob: Job? = null
    private var loadedAccount: NeteaseSession? = null
    private val loadedTabs = mutableSetOf<NeteaseTab>()

    init {
        viewModelScope.launch {
            accountStore.session.collect { session ->
                val sameAccount = loadedAccount?.scopeId == session?.scopeId
                loadedAccount = session
                if (sameAccount) {
                    _uiState.update { it.copy(profile = session?.profile) }
                } else {
                    loadJob?.cancel()
                    loadedTabs.clear()
                    _uiState.update {
                        NeteaseRecommendUiState(
                            profile = session?.profile,
                            accountScope = session?.scopeId,
                            currentTab = it.currentTab,
                            isLoginDialogOpen = it.isLoginDialogOpen,
                            signingOut = it.signingOut,
                            qrState = it.qrState,
                        )
                    }
                    loadDataForTab(_uiState.value.currentTab)
                }
            }
        }
    }

    fun switchTab(tab: NeteaseTab) {
        if (_uiState.value.currentTab == tab) return
        _uiState.update { it.copy(currentTab = tab, error = null, isLoading = false) }
        loadDataForTab(tab)
    }

    fun refreshCurrentTab() {
        loadDataForTab(_uiState.value.currentTab, force = true)
    }

    fun loadMorePlaylists() {
        val state = _uiState.value
        if (state.currentTab != NeteaseTab.PLAYLISTS || state.isLoading || state.error != null) return
        val offset = state.playlistNextOffset ?: return
        loadDataForTab(NeteaseTab.PLAYLISTS, force = true, offset = offset)
    }

    private fun loadDataForTab(tab: NeteaseTab, force: Boolean = false, offset: Int = 0) {
        loadJob?.cancel()
        val session = loadedAccount ?: return
        if (!force && tab in loadedTabs) return

        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, playlistPageError = null) }
            try {
                when (tab) {
                    NeteaseTab.RADAR -> {
                        val radar = NeteaseApi.getPrivateRadar(session.cookie).getOrThrow()
                        ensureActive()
                        _uiState.update { it.copy(radarResult = radar, isLoading = false) }
                    }
                    NeteaseTab.DAILY -> {
                        val songs = NeteaseApi.getDailyRecommendSongs(session.cookie).getOrThrow()
                        ensureActive()
                        _uiState.update { it.copy(dailySongs = songs, isLoading = false) }
                    }
                    NeteaseTab.PLAYLISTS -> {
                        val page = NeteaseApi.getUserPlaylists(session.cookie, session.profile.userId, offset).getOrThrow()
                        ensureActive()
                        _uiState.update {
                            val items = if (offset == 0) page.items else (it.playlists + page.items).distinctBy { p -> p.id }
                            it.copy(playlists = items, playlistNextOffset = page.nextOffset, isLoading = false)
                        }
                    }
                }
                loadedTabs.add(tab)
            } catch (e: CancellationException) {
                throw e
            } catch (_: NeteaseLoginExpired) {
                accountStore.logout(expectedScope = session.scopeId)
            } catch (e: Exception) {
                val message = e.message ?: "网络请求失败"
                _uiState.update {
                    if (offset == 0) it.copy(error = message, isLoading = false)
                    else it.copy(playlistPageError = message, isLoading = false)
                }
            }
        }
    }

    // ── 登录管理 ──

    fun openLoginDialog() {
        _uiState.update { if (it.signingOut) it else it.copy(isLoginDialogOpen = true) }
    }

    fun closeLoginDialog() {
        stopQrLogin()
        _uiState.update { it.copy(isLoginDialogOpen = false) }
    }

    fun stopQrLogin() { qrPollingJob?.cancel() }

    fun startQrLogin() {
        qrPollingJob?.cancel()
        qrPollingJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    qrState = QrUiState(
                        isLoading = true,
                        statusText = "正在生成登录二维码…"
                    )
                )
            }
            val keyRes = NeteaseApi.createQrKey()
            if (keyRes.isFailure) {
                _uiState.update {
                    it.copy(
                        qrState = it.qrState.copy(
                            isLoading = false,
                            error = keyRes.exceptionOrNull()?.message ?: "生成二维码失败"
                        )
                    )
                }
                return@launch
            }

            val unikey = keyRes.getOrThrow()
            val qrUrl = "https://music.163.com/login?codekey=$unikey"
            val bitmap = withContext(Dispatchers.Default) {
                generateQrBitmap(qrUrl)
            }

            _uiState.update {
                it.copy(
                    qrState = QrUiState(
                        isLoading = false,
                        unikey = unikey,
                        qrBitmap = bitmap,
                        statusText = "请使用网易云音乐 APP 扫一扫"
                    )
                )
            }

            // 开启轮询 (最长等待 3 分钟)
            val startTime = System.currentTimeMillis()
            while (System.currentTimeMillis() - startTime < 180_000) {
                delay(2000)
                val status = NeteaseApi.checkQrLogin(unikey)
                when (status) {
                    is QrLoginStatus.WaitingScan -> {
                        _uiState.update {
                            it.copy(qrState = it.qrState.copy(statusText = "请使用网易云音乐 APP 扫码"))
                        }
                    }
                    is QrLoginStatus.WaitingConfirm -> {
                        _uiState.update {
                            it.copy(qrState = it.qrState.copy(statusText = "已扫码，请在手机上点击确认"))
                        }
                    }
                    is QrLoginStatus.Success -> {
                        _uiState.update {
                            it.copy(
                                qrState = it.qrState.copy(
                                    isSuccess = true,
                                    statusText = "授权成功，正在同步账号…"
                                )
                            )
                        }
                        val saveRes = accountStore.saveLogin(status.cookie)
                        if (saveRes.isSuccess) {
                            delay(600)
                            closeLoginDialog()
                        } else {
                            _uiState.update {
                                it.copy(
                                    qrState = it.qrState.copy(
                                        error = "获取账号资料失败: ${saveRes.exceptionOrNull()?.message}"
                                    )
                                )
                            }
                        }
                        return@launch
                    }
                    is QrLoginStatus.Expired -> {
                        _uiState.update {
                            it.copy(
                                qrState = it.qrState.copy(
                                    isExpired = true,
                                    statusText = "二维码已过期，请点击刷新"
                                )
                            )
                        }
                        return@launch
                    }
                    is QrLoginStatus.Error -> {
                        // 网络轻微抖动重试
                    }
                }
            }
            _uiState.update {
                it.copy(
                    qrState = it.qrState.copy(
                        isExpired = true,
                        statusText = "扫码超时，请点击刷新"
                    )
                )
            }
        }
    }

    // 验证任务由当前登录标签持有；切换标签或关闭弹窗时取消，旧结果不会关闭新弹窗。
    suspend fun loginWithCookie(rawCookie: String): String? {
        val result = accountStore.saveLogin(rawCookie)
        if (result.isFailure) return result.exceptionOrNull()?.message ?: "账号验证失败，请重试"
        closeLoginDialog()
        return null
    }

    fun logout() {
        if (_uiState.value.signingOut) return
        _uiState.update { it.copy(signingOut = true) }
        viewModelScope.launch {
            closeLoginDialog()
            loadJob?.cancel()
            accountStore.logout()
            try {
                neteaseWebLogin.clear()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 即使设备的 WebView 不可用，也要退出播放器内的账号。
            } finally {
                _uiState.update { it.copy(signingOut = false) }
            }
        }
    }

    private fun generateQrBitmap(content: String, size: Int = 512): Bitmap {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 1
        )
        val bitMatrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size, hints)
        val width = bitMatrix.width
        val height = bitMatrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                pixels[y * width + x] = if (bitMatrix[x, y]) Color.BLACK else Color.WHITE
            }
        }
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
        return bitmap
    }

    override fun onCleared() {
        super.onCleared()
        qrPollingJob?.cancel()
        loadJob?.cancel()
    }
}
