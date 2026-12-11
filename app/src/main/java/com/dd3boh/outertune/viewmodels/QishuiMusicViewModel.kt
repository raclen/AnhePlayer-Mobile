package com.dd3boh.outertune.viewmodels

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dd3boh.outertune.source.lx.LxPlaylistInfo
import com.dd3boh.outertune.source.qishui.QishuiAccountApi
import com.dd3boh.outertune.source.qishui.QishuiAccountStore
import com.dd3boh.outertune.source.qishui.QishuiLoginCredentials
import com.dd3boh.outertune.source.qishui.QishuiLoginExpired
import com.dd3boh.outertune.source.qishui.QishuiProfile
import com.dd3boh.outertune.source.qishui.QishuiQrStatus
import com.dd3boh.outertune.source.qishui.QishuiQrTicket
import com.dd3boh.outertune.source.qishui.QishuiSmsTicket
import com.dd3boh.outertune.utils.AppLogManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

internal enum class QishuiMusicTab(val label: String) {
    CREATED("我创建的"), COLLECTED("我收藏的"),
}

internal data class QishuiMusicState(
    val restoring: Boolean = true,
    val profile: QishuiProfile? = null,
    val accountScope: String? = null,
    val tab: QishuiMusicTab = QishuiMusicTab.CREATED,
    val playlists: List<LxPlaylistInfo> = emptyList(),
    val loading: Boolean = false,
    val signingOut: Boolean = false,
    val error: String? = null,
)

internal data class QishuiLoginState(
    val qr: QishuiQrTicket? = null,
    val polling: Boolean = false,
    val busy: Boolean = false,
    val cooldown: Int = 0,
    val message: String = "",
    val error: String? = null,
)

@HiltViewModel
internal class QishuiMusicViewModel @Inject constructor(application: Application) : AndroidViewModel(application) {
    private val TAG = "QishuiMusicVM"
    private val account = QishuiAccountStore.getInstance(application)
    private val mutableState = MutableStateFlow(QishuiMusicState())
    val state = mutableState.asStateFlow()
    private val mutableLogin = MutableStateFlow(QishuiLoginState())
    val loginState = mutableLogin.asStateFlow()
    private var loadJob: Job? = null
    private var loginJob: Job? = null
    private var cooldownJob: Job? = null
    private var smsTicket: QishuiSmsTicket? = null
    private var loginGeneration = 0L

    init {
        viewModelScope.launch {
            account.awaitSession()
            account.session.collect { session ->
                val previous = state.value
                if (!previous.restoring && previous.accountScope == session?.scopeId) return@collect
                loadJob?.cancel()
                mutableState.value = QishuiMusicState(
                    restoring = false,
                    profile = session?.profile,
                    accountScope = session?.scopeId,
                    tab = previous.tab,
                    signingOut = previous.signingOut,
                )
                if (session != null) load(previous.tab)
            }
        }
    }

    fun select(tab: QishuiMusicTab) {
        if (state.value.tab == tab) return
        loadJob?.cancel()
        mutableState.update { it.copy(tab = tab, playlists = emptyList(), error = null) }
        load(tab)
    }

    fun refresh() = load(state.value.tab)

    fun retry() = load(state.value.tab)

    fun logout() {
        if (state.value.signingOut) return
        mutableState.update { it.copy(signingOut = true, loading = false, error = null) }
        loadJob?.cancel()
        viewModelScope.launch {
            account.logout(account.session.value)
            mutableState.update { it.copy(signingOut = false) }
        }
    }

    private fun load(tab: QishuiMusicTab) {
        val session = account.session.value ?: return
        val before = state.value
        if (session.scopeId != before.accountScope || before.signingOut) return
        loadJob?.cancel()
        mutableState.update { it.copy(loading = true, error = null) }
        loadJob = viewModelScope.launch {
            try {
                val page = if (tab == QishuiMusicTab.CREATED) {
                    QishuiAccountApi.playlists(session.credential).getOrThrow()
                } else {
                    QishuiAccountApi.collectedPlaylists(session.credential).getOrThrow()
                }
                currentCoroutineContext().ensureActive()
                if (account.session.value !== session) return@launch
                mutableState.update { it.copy(playlists = page.items, loading = false) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: QishuiLoginExpired) {
                account.logout(expected = session)
            } catch (error: Exception) {
                mutableState.update {
                    it.copy(loading = false, error = error.message ?: "加载汽水音乐失败，请重试")
                }
            }
        }
    }

    fun createQr() {
        if (mutableLogin.value.busy) return
        val request = ++loginGeneration
        loginJob?.cancel()
        smsTicket = null
        mutableLogin.update {
            it.copy(qr = null, polling = false, busy = true, message = "正在生成登录二维码…", error = null)
        }
        loginJob = viewModelScope.launch {
            try {
                val ticket = withTimeoutOrNull(45_000) { QishuiAccountApi.createQr() }?.getOrThrow()
                    ?: throw IllegalStateException("二维码生成超时，请重试")
                if (request != loginGeneration) return@launch
                mutableLogin.update {
                    it.copy(
                        qr = ticket,
                        busy = false,
                        polling = true,
                        message = "请使用抖音 App 扫码，确认「汽水音乐车载版」授权",
                    )
                }
                val lifespan = (ticket.expiresAt - System.currentTimeMillis()).coerceIn(0, 300_000)
                val deadline = SystemClock.elapsedRealtime() + lifespan
                var failures = 0
                var pollDelay = 2_500L
                while (request == loginGeneration && SystemClock.elapsedRealtime() < deadline) {
                    delay(pollDelay)
                    try {
                        val check = withTimeoutOrNull(12_000) { QishuiAccountApi.checkQr(ticket) }?.getOrThrow()
                            ?: throw IllegalStateException("扫码状态查询超时")
                        if (request != loginGeneration) return@launch
                        failures = 0
                        pollDelay = 2_500L
                        when (check.status) {
                            QishuiQrStatus.WAITING -> {
                                // 服务端 error_code=7 是临时限流，冷却后继续轮询，不判失败。
                                if (check.throttled) pollDelay = 5_000L
                                mutableLogin.update {
                                    it.copy(message = check.message.ifBlank { "等待扫码" })
                                }
                            }
                            QishuiQrStatus.SCANNED -> mutableLogin.update {
                                it.copy(message = check.message)
                            }
                            QishuiQrStatus.CONFIRMED -> {
                                // 车机协议的授权码只能兑换一次，兑换放在轮询循环外完成。
                                val authCode = check.authCode
                                    ?: throw IllegalStateException("授权码缺失，请重新扫码")
                                mutableLogin.update {
                                    it.copy(message = "已授权，正在获取登录凭据…")
                                }
                                val credentials = withTimeoutOrNull(30_000) {
                                    QishuiAccountApi.completeQrLogin(authCode)
                                }?.getOrThrow()
                                    ?: throw IllegalStateException("获取登录凭据超时，请重新扫码")
                                if (request != loginGeneration) return@launch
                                completeLogin(credentials)
                                return@launch
                            }
                            QishuiQrStatus.SUCCESS -> {
                                val credentials = check.credentials
                                    ?: throw IllegalStateException("登录响应缺少凭证，请重新扫码")
                                completeLogin(credentials)
                                return@launch
                            }
                            QishuiQrStatus.EXPIRED, QishuiQrStatus.FAILED -> {
                                mutableLogin.update {
                                    it.copy(
                                        qr = null,
                                        polling = false,
                                        message = check.message,
                                        error = if (check.status == QishuiQrStatus.FAILED) check.message else null,
                                    )
                                }
                                return@launch
                            }
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        currentCoroutineContext().ensureActive()
                        if (request != loginGeneration) return@launch
                        failures++
                        if (failures >= 5) throw error
                        mutableLogin.update { it.copy(message = "状态查询失败，正在重试（$failures/5）") }
                    }
                }
                if (request == loginGeneration) {
                    mutableLogin.update { it.copy(qr = null, polling = false, message = "二维码已失效，请重新生成") }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLogManager.w(TAG, "汽水扫码登录失败：${error.message ?: "未知原因"}")
                if (request == loginGeneration) mutableLogin.update {
                    it.copy(qr = null, busy = false, polling = false, message = "", error = error.message ?: "扫码登录失败，请重试")
                }
            }
        }
    }

    fun sendSms(mobile: String) {
        if (!mobile.matches(Regex("1[0-9]{10}"))) {
            mutableLogin.update { it.copy(error = "请输入有效的 11 位手机号") }
            return
        }
        if (mutableLogin.value.cooldown > 0 || mutableLogin.value.busy) return
        val request = ++loginGeneration
        loginJob?.cancel()
        mutableLogin.update {
            it.copy(qr = null, polling = false, busy = true, message = "正在发送验证码…", error = null)
        }
        loginJob = viewModelScope.launch {
            try {
                val ticket = QishuiAccountApi.sendSms(mobile).getOrThrow()
                if (request != loginGeneration) return@launch
                smsTicket = ticket
                mutableLogin.update {
                    it.copy(busy = false, message = "验证码已发送，请留意短信", cooldown = 60)
                }
                startCooldown()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (request == loginGeneration) mutableLogin.update {
                    it.copy(busy = false, message = "", error = error.message ?: "发送验证码失败，请重试")
                }
            }
        }
    }

    fun loginSms(mobile: String, code: String) {
        if (!mobile.matches(Regex("1[0-9]{10}")) || !code.matches(Regex("[0-9]{6}"))) {
            mutableLogin.update { it.copy(error = "请输入 11 位手机号和 6 位短信验证码") }
            return
        }
        if (mutableLogin.value.busy) return
        val normalized = QishuiAccountApi.normalizeMobile(mobile)
        val ticket = smsTicket
        if (ticket == null || normalized != ticket.mobile) {
            mutableLogin.update { it.copy(error = "请先向该手机号发送验证码") }
            return
        }
        val request = ++loginGeneration
        loginJob?.cancel()
        mutableLogin.update {
            it.copy(qr = null, polling = false, busy = true, message = "正在登录…", error = null)
        }
        loginJob = viewModelScope.launch {
            try {
                val credentials = QishuiAccountApi.loginSms(ticket, code).getOrThrow()
                if (request != loginGeneration) return@launch
                completeLogin(credentials)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLogManager.w(TAG, "汽水手机号登录失败：${error.message ?: "未知原因"}")
                if (request == loginGeneration) mutableLogin.update {
                    it.copy(busy = false, message = "", error = error.message ?: "手机号登录失败，请重试")
                }
            }
        }
    }

    fun cancelLogin() {
        loginGeneration++
        loginJob?.cancel()
        loginJob = null
        smsTicket = null
        mutableLogin.update {
            it.copy(qr = null, polling = false, busy = false, message = "", error = null)
        }
    }

    /** 登录成功后先验证账号资料；资料接口暂时不可用时退回上游登录响应里的账号信息。 */
    private suspend fun completeLogin(credentials: QishuiLoginCredentials) {
        mutableLogin.update {
            it.copy(qr = null, polling = false, busy = true, message = "正在验证汽水账号…", error = null)
        }
        val profileResult = QishuiAccountApi.profile(credentials.credential)
        val profile = profileResult.getOrNull() ?: credentials.profile
        if (profile == null) {
            val error = profileResult.exceptionOrNull()
            throw IllegalStateException(error?.message ?: "已登录，但暂时无法读取账号资料，请稍后重试")
        }
        val error = account.signIn(credentials, profile)
        if (error != null) throw IllegalStateException(error)
        smsTicket = null
        cooldownJob?.cancel()
        mutableLogin.value = QishuiLoginState()
    }

    private fun startCooldown() {
        cooldownJob?.cancel()
        cooldownJob = viewModelScope.launch {
            val deadline = SystemClock.elapsedRealtime() + 60_000
            do {
                val remaining = ((deadline - SystemClock.elapsedRealtime() + 999) / 1_000).toInt().coerceAtLeast(0)
                mutableLogin.update { it.copy(cooldown = remaining) }
                if (remaining == 0) break
                delay(1_000)
            } while (true)
        }
    }
}
