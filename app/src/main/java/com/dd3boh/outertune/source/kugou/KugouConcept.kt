package com.dd3boh.outertune.source.kugou

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import com.dd3boh.outertune.constants.KugouPlaybackQualityKey
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.utils.AppLogManager
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.get
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

object KugouConcept {
    internal const val DAILY_RECOMMEND_LIMIT = 30
    private const val TAG = "KugouConcept"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val accountMutex = Mutex()
    private val deviceMutex = Mutex()
    private val claimMutex = Mutex()
    private val renewalMutex = Mutex()
    private val restored = CompletableDeferred<Unit>()
    private val mutableState = MutableStateFlow(KugouAccountState())
    private val version = MutableStateFlow(0L)
    val accountState: StateFlow<KugouAccountState> = mutableState.asStateFlow()
    val sessionVersion: StateFlow<Long> = version.asStateFlow()
    @Volatile private var session = KugouSession()
    private lateinit var context: Context
    private lateinit var store: KugouSessionStore
    private val api = KugouApi { session }
    private val preferences get() = context.getSharedPreferences("kugou_concept_state", Context.MODE_PRIVATE)
    private val qrVersions = java.util.concurrent.ConcurrentHashMap<String, Long>()
    // 只缓存当前授权会话的目录摘要，不落盘；上限与账号列表分页上限一致。
    private val accountPlaylists = linkedMapOf<String, KugouAccountPlaylist>()
    // 每个账号歌单实际有曲目的来源（全局 ID 或 listid 兜底），避免每页重复试探；仅限当前授权会话。
    private val accountSongsSources = linkedMapOf<String, String>()

    @Synchronized fun initialize(context: Context) {
        if (::store.isInitialized) return
        this.context = context.applicationContext
        store = KugouSessionStore(this.context)
        mutableState.update { it.copy(status = KugouAccountStatus.RESTORING) }
        scope.launch {
            try {
                accountMutex.withLock {
                    session = store.read()
                    store.write(session)
                    version.update { it + 1 }
                    publishSession()
                }
                restored.complete(Unit)
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                AppLogManager.e(TAG, "酷狗账号恢复失败，请重新登录", e)
                mutableState.update { it.copy(status = KugouAccountStatus.SIGNED_OUT, error = "酷狗账号恢复失败，请重新登录") }
                restored.completeExceptionally(IOException("酷狗账号恢复失败"))
                return@launch
            }
            if (session.loggedIn) optional { refreshAccount() }
            onForeground()
        }
    }
    private fun requireInitialized() { check(::store.isInitialized) { "酷狗账号尚未初始化" } }
    suspend fun awaitRestored() {
        requireInitialized()
        restored.await()
    }
    private suspend fun requireAccount() {
        awaitRestored()
        check(session.loggedIn && mutableState.value.status != KugouAccountStatus.EXPIRED) { "请前往设置登录酷狗账号" }
        renewSessionIfNeeded()
        check(session.loggedIn && mutableState.value.status != KugouAccountStatus.EXPIRED) { "请前往设置登录酷狗账号" }
    }
    private suspend fun <T> optional(action: suspend () -> T): T? = try { action() }
        catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    private fun publishSession() {
        if (mutableState.value.accountScope != session.accountScope || !session.loggedIn) {
            accountPlaylists.clear()
            accountSongsSources.clear()
        }
        mutableState.update { it.copy(status = when {
            !session.loggedIn -> KugouAccountStatus.SIGNED_OUT
            session.accountExpired -> KugouAccountStatus.EXPIRED
            else -> KugouAccountStatus.SIGNED_IN
        },
            userId = session.userId.takeIf { session.loggedIn }, nickname = session.nickname,
            accountScope = session.accountScope.takeIf { session.loggedIn },
            autoClaimVip = preferences.getBoolean("auto_claim", true), error = null) }
    }
    private suspend fun save(next: KugouSession) = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        store.write(next)
        session = next
        version.update { it + 1 }
        publishSession()
    }
    private fun checkVersion(expected: Long) { check(version.value == expected) { "酷狗账号已变化，请重试" } }

    private suspend fun ensureDevice() {
        awaitRestored()
        deviceMutex.withLock {
            if (session.dfid.isNotBlank()) return@withLock
            val expected = version.value
            val memory = ActivityManager.MemoryInfo().also { (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }
            val space = StatFs(context.filesDir.absolutePath).availableBytes
            val battery = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val device = buildJsonObject {
                put("availableRamSize", memory.availMem); put("availableRomSize", space); put("availableSDSize", space)
                put("basebandVer", ""); put("batteryLevel", battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceAtLeast(0))
                put("batteryStatus", battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS))
                put("brand", Build.BRAND); put("manufacturer", Build.MANUFACTURER); put("device", Build.DEVICE)
                put("buildSerial", "unknown"); put("imei", session.guid); put("imsi", ""); put("uuid", session.guid)
                // 不采集硬件标识，也不捏造传感器数值；未采集项目按空值传输。
            }
            val key = KugouCrypto.randomKey(6)
            val encrypted = KugouCrypto.encryptDevice(device.toString(), key)
            val p = KugouCrypto.rsa(buildJsonObject { put("aes", key); put("uid", session.userId); put("token", session.token) }.toString())
            val bytes = api.raw("/risk/v2/r_register_dev", mapOf("part" to "1", "platid" to "1", "p" to p), encrypted, true, "userservice.kugou.com", includeAccount = false)
            val decoded = runCatching { kugouJson.parseToJsonElement(bytes.toString(Charsets.UTF_8)) as? JsonObject }.getOrNull()
                ?: (kugouJson.parseToJsonElement(KugouCrypto.decryptDevice(bytes, key)) as? JsonObject)
                ?: throw IOException("酷狗设备注册失败")
            api.ensureSuccess(decoded)
            val dfid = decoded.obj("data").text("dfid")
            check(dfid.isNotBlank()) { "酷狗没有返回设备注册信息，请稍后重试" }
            accountMutex.withLock { checkVersion(expected); save(session.copy(dfid = dfid)) }
        }
    }

    suspend fun createQrLogin(): KugouQrLogin {
        ensureDevice()
        val expected = version.value
        val body = api.request("/v2/qrcode", host = "login-user.kugou.com", web = true, includeAccount = false,
            query = mapOf("appid" to "1001", "type" to "1", "plat" to "4", "srcappid" to "2919", "qrcode_txt" to "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=3116&"))
        checkVersion(expected)
        val key = body.obj("data").text("qrcode")
        check(key.isNotBlank()) { "酷狗未返回登录二维码" }
        qrVersions[key] = expected
        AppLogManager.i(TAG, "已生成酷狗登录二维码，等待扫码")
        // 二维码仅由本地绘制，授权 key 不交给图片生成网站。
        return KugouQrLogin(key, "https://h5.kugou.com/apps/loginQRCode/html/index.html?appid=3116&qrcode=" + java.net.URLEncoder.encode(key, "UTF-8"))
    }
    suspend fun checkQrLogin(key: String): KugouQrStatus {
        val expected = qrVersions[key] ?: throw IOException("二维码已失效，请刷新")
        checkVersion(expected)
        val body = api.request("/v2/get_userinfo_qrcode", host = "login-user.kugou.com", web = true, includeAccount = false,
            query = mapOf("plat" to "4", "appid" to "3116", "srcappid" to "2919", "qrcode" to key))
        checkVersion(expected)
        val data = body.obj("data")
        val status = data.number("status")?.toInt() ?: 1
        if (status == 4) {
            completeLogin(data, expected)
            qrVersions.clear()
        } else if (status == 0) qrVersions.remove(key)
        return KugouQrStatus(status, when (status) { 0 -> "二维码已过期"; 2 -> "已扫码，请在酷狗确认授权"; 4 -> "登录成功"; else -> "请用酷狗扫描二维码" })
    }
    suspend fun requestSms(mobile: String) {
        require(mobile.matches(Regex("1\\d{10}"))) { "请输入正确的手机号" }
        ensureDevice()
        // 日志不记录手机号明文。
        AppLogManager.i(TAG, "已请求发送酷狗短信验证码")
        api.request("/v7/send_mobile_code", router = "login.user.kugou.com", post = true, includeAccount = false,
            body = buildJsonObject { put("businessid", 5); put("mobile", mobile); put("plat", 3) })
    }
    suspend fun loginWithSms(mobile: String, code: String, userId: String? = null) {
        require(mobile.matches(Regex("1\\d{10}")) && code.matches(Regex("\\d{4,8}"))) { "请检查手机号和验证码" }
        ensureDevice()
        val expected = version.value
        val time = api.serverNow
        val key = KugouCrypto.randomKey(16)
        val encrypted = KugouCrypto.encryptLogin(buildJsonObject { put("mobile", mobile); put("code", code) }.toString(), key)
        val t1 = KugouCrypto.encryptHex("|$time", "5e4ef500e9597fe004bd09a46d8add98", "04bd09a46d8add98")
        val t2 = KugouCrypto.encryptHex("${session.guid}|0f607264fc6318a92b9e13c65db7cd3c||${Build.DEVICE}|$time", "fd14b35e3f81af3817a20ae7adae7020", "17a20ae7adae7020")
        val body = buildJsonObject {
            put("plat", 1); put("support_multi", 1); put("t1", t1); put("t2", t2); put("clienttime_ms", time)
            put("mobile", mobile.take(2) + "*****" + mobile.takeLast(1)); put("key", KugouCrypto.parameterKey(time.toString()))
            put("pk", KugouCrypto.rsa(buildJsonObject { put("clienttime_ms", time); put("key", key) }.toString(), raw = true).uppercase())
            put("params", encrypted); put("dfid", session.dfid); put("dev", Build.DEVICE); put("gitversion", "5f0b7c4")
            userId?.let { put("userid", it) }
        }
        val result = api.request("/v7/login_by_verifycode", host = "loginserviceretry.kugou.com", body = body, includeAccount = false,
            extraHeaders = mapOf("support-calm" to "1", "User-Agent" to "Android16-1070-11440-130-0-LOGIN-wifi"), checkBusiness = false)
        val choices = result.obj("data").rows("info_list").mapNotNull {
            it.text("userid", "kugouid").takeIf(String::isNotBlank)?.let { id -> KugouLoginAccount(id, it.text("nickname", "nick_name").ifBlank { id }) }
        }
        if (choices.isNotEmpty() && userId == null) throw KugouAccountSelectionException(choices)
        api.ensureSuccess(result)
        completeLogin(KugouLoginProtocol.unpack(result.obj("data"), key), expected)
    }
    private suspend fun completeLogin(data: JsonObject, expected: Long) {
        accountMutex.withLock {
            checkVersion(expected)
            val userId = data.text("userid", "kugouid")
            val token = data.text("token")
            check(userId.isNotBlank() && userId != "0" && token.isNotBlank()) { "酷狗登录响应缺少有效账号信息" }
            save(session.copy(userId = userId, token = token, t1 = data.text("t1"), nickname = data.text("nickname", "nick_name"), vipType = data.text("vip_type"), vipToken = data.text("vip_token"), renewedAt = api.serverNow).withNewLoginScope())
            mutableState.update { it.copy(claimStatus = KugouClaimStatus.IDLE, claimMessage = "", vipDescription = "") }
        }
        // 日志只记脱敏账号状态，不记录 userId、token 等凭据内容。
        AppLogManager.i(TAG, "酷狗登录成功（${if (session.loggedIn) "已登录" else "登录态异常"}）")
        onForeground()
        scope.launch { optional { refreshAccount() } }
    }
    private suspend fun renewSessionIfNeeded(force: Boolean = false, expectedVersion: Long? = null) = renewalMutex.withLock {
        ensureDevice()
        if (expectedVersion != null && version.value != expectedVersion) return@withLock
        val current = session
        if (!current.loggedIn || mutableState.value.status == KugouAccountStatus.EXPIRED) return@withLock
        val now = api.serverNow
        if (!force && current.renewedAt > 0 && now - current.renewedAt in 0 until TimeUnit.HOURS.toMillis(20)) return@withLock
        val attemptKey = "renew_attempt_${current.userId}"
        if (!force && now - preferences.getLong(attemptKey, 0) in 0 until TimeUnit.MINUTES.toMillis(30)) return@withLock
        val expected = version.value
        preferences.edit().putLong(attemptKey, now).apply()
        try {
            val key = KugouCrypto.randomKey(16)
            val response = api.request("/v5/login_by_token", router = "login.user.kugou.com",
                body = KugouLoginProtocol.renewBody(current, now, Build.DEVICE, key), sessionOverride = current)
            checkVersion(expected)
            val data = KugouLoginProtocol.unpack(response.obj("data"), key)
            val userId = data.text("userid", "kugouid").ifBlank { current.userId }
            val token = data.text("token")
            check(userId == current.userId && token.isNotBlank()) { "酷狗续期响应未确认原账号，请重新登录" }
            accountMutex.withLock {
                checkVersion(expected)
                save(current.copy(token = token, t1 = data.text("t1").ifBlank { current.t1 },
                    vipType = data.text("vip_type").ifBlank { current.vipType }, vipToken = data.text("vip_token").ifBlank { current.vipToken }, renewedAt = api.serverNow))
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            AppLogManager.e(TAG, "酷狗账号续期失败：${e.message ?: "未知原因"}", e)
            accountMutex.withLock {
                checkVersion(expected)
                if (e is KugouApiException && e.authenticationExpired) markExpired()
                else mutableState.update { it.copy(error = "账号安全续期暂未完成，可稍后重试或重新登录") }
            }
            throw e
        }
    }
    private fun markExpired() {
        accountPlaylists.clear()
        accountSongsSources.clear()
        // 过期也撤销 scope 并持久化，防止进程重建或 StateFlow 合并瞬时状态后旧详情重新生效。
        session = session.withExpiredScope()
        version.update { it + 1 }
        AppLogManager.w(TAG, "酷狗登录已失效，标记账号过期并取消自动领取")
        mutableState.update { it.copy(status = KugouAccountStatus.EXPIRED, accountScope = session.accountScope,
            claimStatus = KugouClaimStatus.NEED_LOGIN, error = "酷狗登录已失效，请重新登录") }
        KugouVipClaimWorker.cancel(context)
        try { store.write(session) } catch (_: Exception) {
            AppLogManager.w(TAG, "酷狗账号过期状态保存失败，请重新登录")
        }
    }
    suspend fun refreshAccount() {
        requireAccount()
        ensureDevice()
        val expected = version.value
        try {
            val now = api.serverNow / 1000
            val body = buildJsonObject {
                put("visit_time", now); put("usertype", 1); put("userid", session.userId)
                put("p", KugouCrypto.rsa(buildJsonObject { put("token", session.token); put("clienttime", now) }.toString(), raw = true).uppercase())
            }
            val profile = api.request("/v3/get_my_info", query = mapOf("plat" to "1"), body = body, router = "usercenter.kugou.com").obj("data")
            checkVersion(expected)
            val name = profile.text("nickname", "nick_name", "username").ifBlank { session.nickname }
            accountMutex.withLock {
                checkVersion(expected)
                store.write(session.copy(nickname = name))
                session = session.copy(nickname = name)
                mutableState.update { it.copy(status = KugouAccountStatus.SIGNED_IN, nickname = name, error = null) }
            }
            try {
                val vip = api.request("/v1/get_union_vip", host = "kugouvip.kugou.com", query = mapOf("busi_type" to "concept")).obj("data")
                checkVersion(expected)
                val entries = vip.rows("busi_vip", "vip_list")
                val active = entries.filter { it.number("is_vip") == 1L }
                val text = if (active.isEmpty()) "暂无已确认的 VIP 权益" else active.joinToString("；") {
                    val kind = it.text("product_name", "vip_name", "product_type").ifBlank { "VIP" }
                    val end = it.text("end_time", "expire_time", "vip_end_time")
                    kind + end.takeIf(String::isNotBlank)?.let { "（到期：$it）" }.orEmpty()
                }
                accountMutex.withLock { checkVersion(expected); mutableState.update { it.copy(vipDescription = text) } }
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                accountMutex.withLock { checkVersion(expected); mutableState.update { it.copy(vipDescription = "VIP 状态暂时无法确认") } }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            accountMutex.withLock {
                checkVersion(expected)
                if (e is KugouApiException && e.authenticationExpired) markExpired()
                else mutableState.update { it.copy(error = "账号状态暂时无法验证，请检查网络或稍后重试") }
            }
            throw e
        }
    }
    suspend fun logout() {
        awaitRestored()
        accountMutex.withLock {
            save(session.copy(userId = "0", token = "", t1 = "", nickname = "", vipType = "0", vipToken = "", renewedAt = 0, accountScope = "", accountExpired = false))
            mutableState.value = KugouAccountState(autoClaimVip = preferences.getBoolean("auto_claim", true))
            qrVersions.clear()
            KugouVipClaimWorker.cancel(context)
        }
        AppLogManager.i(TAG, "酷狗账号已退出登录")
    }
    suspend fun setAutoClaimVip(enabled: Boolean) {
        requireInitialized()
        withContext(Dispatchers.IO) { check(preferences.edit().putBoolean("auto_claim", enabled).commit()) { "自动领取设置保存失败" } }
        mutableState.update { it.copy(autoClaimVip = enabled) }
        if (enabled) onForeground() else KugouVipClaimWorker.cancel(context)
    }
    fun onForeground() {
        if (!::store.isInitialized || !session.loggedIn || mutableState.value.status == KugouAccountStatus.EXPIRED || !mutableState.value.autoClaimVip) return
        KugouVipClaimWorker.schedule(context)
        scope.launch { optional { claimDailyVip() } }
    }
    suspend fun claimDailyVip(manual: Boolean = false): KugouClaimStatus = claimMutex.withLock {
        awaitRestored()
        if (!session.loggedIn || mutableState.value.status == KugouAccountStatus.EXPIRED) {
            mutableState.update { it.copy(claimStatus = KugouClaimStatus.NEED_LOGIN, claimMessage = "请先登录酷狗账号") }
            return@withLock KugouClaimStatus.NEED_LOGIN
        }
        if (!manual && !mutableState.value.autoClaimVip) return@withLock KugouClaimStatus.IDLE
        val checkingUser = session.userId
        try { requireAccount(); ensureDevice() }
        catch (e: CancellationException) { throw e } catch (_: Exception) {
            return@withLock accountMutex.withLock {
                if (session.userId != checkingUser) return@withLock KugouClaimStatus.IDLE
                val status = if (mutableState.value.status == KugouAccountStatus.EXPIRED) KugouClaimStatus.NEED_LOGIN else KugouClaimStatus.ERROR
                mutableState.update { it.copy(claimStatus = status, claimMessage = if (status == KugouClaimStatus.NEED_LOGIN) "请重新登录酷狗账号" else "账号或网络状态尚未确认，请稍后重试", lastClaimCheck = api.serverNow) }
                status
            }
        }
        val (expected, current) = accountMutex.withLock { version.value to session }
        val day = claimDay()
        val key = "claim_${current.userId}_$day"
        if (preferences.getBoolean(key, false)) {
            accountMutex.withLock { checkVersion(expected); mutableState.update { it.copy(claimStatus = KugouClaimStatus.ALREADY_CLAIMED, claimMessage = "今日免费 VIP 权益已领取（不代表已升级概念版 VIP）", lastClaimCheck = api.serverNow) } }
            return@withLock KugouClaimStatus.ALREADY_CLAIMED
        }
        val last = preferences.getLong("attempt_${current.userId}", 0)
        if (!manual && api.serverNow - last in 0 until TimeUnit.MINUTES.toMillis(15)) return@withLock mutableState.value.claimStatus
        accountMutex.withLock {
            checkVersion(expected)
            mutableState.update { it.copy(claimStatus = KugouClaimStatus.CHECKING, claimMessage = "正在检查今日领取状态", lastClaimCheck = api.serverNow) }
        }
        preferences.edit().putLong("attempt_${current.userId}", api.serverNow).apply()
        try {
            val record = api.request("/youth/v1/activity/get_month_vip_record", query = mapOf("latest_limit" to "100"), sessionOverride = current)
            checkVersion(expected)
            check(api.hasConfirmedServerTime) { "未能确认官方当前日期，请检查设备时钟后重试" }
            check(day == claimDay()) { "领取日期已变化，请重新检查" }
            val already = KugouParser.containsClaimDate(record, day)
            val pending = preferences.getBoolean("pending_$key", false)
            if (pending && !already) {
                accountMutex.withLock { checkVersion(expected); mutableState.update { it.copy(claimStatus = KugouClaimStatus.ERROR, claimMessage = "上次领取结果待服务端确认，暂不重复提交") } }
                return@withLock KugouClaimStatus.ERROR
            }
            if (!already) {
                accountMutex.withLock {
                    checkVersion(expected)
                    check(manual || mutableState.value.autoClaimVip) { "自动领取已关闭" }
                    check(day == claimDay()) { "领取日期已变化，请重新检查" }
                    check(preferences.edit().putBoolean("pending_$key", true).commit()) { "领取状态保存失败，未提交领取" }
                }
                // 有写入副作用的领取请求不做自动重放；超时后只复核服务端记录。
                val response = api.request("/youth/v1/recharge/receive_vip_listen_song", query = mapOf("source_id" to "90139", "receive_day" to day), post = true, sessionOverride = current)
                checkVersion(expected)
                check(response.number("status") == 1L) { "领取结果未确认，请稍后检查" }
            }
            val status = if (already) KugouClaimStatus.ALREADY_CLAIMED else KugouClaimStatus.CLAIMED
            accountMutex.withLock {
                checkVersion(expected)
                check(preferences.edit().putBoolean(key, true).remove("pending_$key").commit()) { "领取状态保存失败，请稍后复核" }
                mutableState.update { it.copy(claimStatus = status, claimMessage = if (already) "服务端已确认今日免费权益领取（会员类型请查看账号资料）" else "今日畅听 VIP 领取成功", lastClaimCheck = api.serverNow) }
            }
            AppLogManager.i(TAG, if (already) "酷狗免费 VIP 领取复核完成（服务端已确认）" else "酷狗今日畅听 VIP 领取成功")
            optional { refreshAccount() }
            status
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            accountMutex.withLock {
                if (version.value != expected) return@withLock KugouClaimStatus.IDLE
                val status = when {
                    e is KugouApiException && e.code == 131001L -> {
                        check(preferences.edit().putBoolean(key, true).remove("pending_$key").commit()) { "领取状态保存失败" }
                        KugouClaimStatus.ALREADY_CLAIMED
                    }
                    e is KugouApiException && e.code == 20028L -> KugouClaimStatus.NEED_OFFICIAL_APP
                    e is KugouApiException && e.authenticationExpired -> { markExpired(); KugouClaimStatus.NEED_LOGIN }
                    e is KugouApiException && e.ineligible -> KugouClaimStatus.INELIGIBLE
                    else -> KugouClaimStatus.ERROR
                }
                if (e is KugouApiException && status != KugouClaimStatus.ALREADY_CLAIMED) preferences.edit().remove("pending_$key").commit()
                AppLogManager.e(TAG, "酷狗 VIP 领取未完成（${status.name}）：${e.message ?: "未知原因"}", e)
                mutableState.update { it.copy(claimStatus = status, claimMessage = when (status) {
                    KugouClaimStatus.ALREADY_CLAIMED -> "今日免费 VIP 权益已领取（不代表已升级概念版 VIP）"
                    KugouClaimStatus.NEED_OFFICIAL_APP -> "账号需要验证，请前往官方酷狗 APP 处理"
                    KugouClaimStatus.NEED_LOGIN -> "登录已失效，请重新登录"
                    KugouClaimStatus.INELIGIBLE -> "当前账号暂不符合领取条件，请在官方客户端查看资格"
                    else -> "领取未完成，请检查网络或稍后复核"
                }, lastClaimCheck = api.serverNow) }
                status
            }
        }
    }
    private fun claimDay(): String = Instant.ofEpochMilli(api.serverNow).atZone(ZoneId.of("Asia/Shanghai")).toLocalDate().toString()

    fun isAccountScopeActive(expectedScope: String): Boolean = accountState.value.matchesAccountScope(expectedScope)

    private fun checkAccountScope(expectedScope: String) {
        check(isAccountScopeActive(expectedScope)) { "酷狗账号授权已变化，请返回我的歌单重新打开" }
    }

    private suspend fun accountSnapshot(expectedScope: String): KugouSession {
        awaitRestored()
        checkAccountScope(expectedScope)
        requireAccount(); ensureDevice()
        return accountMutex.withLock {
            checkAccountScope(expectedScope)
            check(session.accountScope == expectedScope && session.loggedIn) { "酷狗账号授权已变化" }
            session
        }
    }

    private suspend fun accountPlaylistRequest(
        path: String,
        current: KugouSession,
        body: JsonObject? = null,
        query: Map<String, String> = emptyMap(),
        router: String? = KugouAccountPlaylistProtocol.ROUTER,
    ): JsonObject {
        try {
            val response = api.request(path, query = query, body = body, router = router, sessionOverride = current)
            checkAccountScope(current.accountScope)
            return response
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            accountMutex.withLock {
                checkAccountScope(current.accountScope)
                // 续期中的旧 token 失败不能让新 token 失效，但该响应也不能当成有效数据。
                if (e is KugouApiException && e.authenticationExpired && session.token == current.token) markExpired()
            }
            throw e
        }
    }

    suspend fun getAccountPlaylists(accountScope: String, page: Int = 1): KugouAccountPage<KugouAccountPlaylist> {
        val current = accountSnapshot(accountScope)
        val body = KugouAccountPlaylistProtocol.listBody(current, page)
        val parsed = KugouAccountPlaylistProtocol.playlists(
            accountPlaylistRequest(KugouAccountPlaylistProtocol.LIST_PATH, current, body, KugouAccountPlaylistProtocol.accountQuery), current.userId)
        val result = parsed.copy(items = resolveAccountPlaylistCounts(parsed.items, current))
        accountMutex.withLock {
            checkAccountScope(accountScope)
            result.items.forEach { accountPlaylists[it.listId] = it }
            while (accountPlaylists.size > KugouAccountPagination.MAX_PAGES * KugouAccountPlaylistProtocol.PAGE_SIZE) {
                accountPlaylists.remove(accountPlaylists.keys.first())
            }
        }
        return result
    }

    // 收藏歌单在账号列表行的数量只统计本人副本（常为 0 或滞后），用详情接口按全局 ID 批量取原歌单真实曲目数。
    private suspend fun resolveAccountPlaylistCounts(
        items: List<KugouAccountPlaylist>,
        current: KugouSession,
    ): List<KugouAccountPlaylist> {
        val pending = items.filter { it.globalId.isNotBlank() && (it.isCollected || (it.songCount ?: 0L) <= 0L) }
        if (pending.isEmpty()) return items
        val counts = mutableMapOf<String, Long>()
        pending.map { it.globalId }.distinct().chunked(KugouAccountPlaylistProtocol.PAGE_SIZE).forEach { gids ->
            try {
                val response = accountPlaylistRequest(
                    path = KugouAccountPlaylistProtocol.DETAIL_PATH,
                    current = current,
                    body = KugouAccountPlaylistProtocol.detailBody(current, gids),
                    router = KugouAccountPlaylistProtocol.DETAIL_ROUTER,
                )
                counts.putAll(KugouAccountPlaylistProtocol.detailCounts(response))
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                // 补数失败不能拖垮歌单列表，保留列表行给出的数量。
                AppLogManager.w(TAG, "酷狗账号歌单数量补全失败：${e.message ?: "未知原因"}")
            }
        }
        if (counts.isEmpty()) return items
        return items.map { item ->
            val resolved = counts[item.globalId]?.takeIf { it > 0L }
            // 收藏歌单以详情接口的原歌单数量为准；其它歌单只在列表行没给出数量时补全。
            val useDetail = resolved != null && (item.isCollected || (item.songCount ?: 0L) <= 0L)
            if (useDetail) item.copy(songCount = resolved) else item
        }
    }

    suspend fun getAccountPlaylist(accountScope: String, listId: String): KugouAccountPlaylist {
        awaitRestored()
        accountMutex.withLock { checkAccountScope(accountScope); accountPlaylists[listId] }?.let { return it }
        // 导航恢复后从本人的账号列表重建摘要，不从公共目录补标题或借用他人权限。
        var pagination = KugouAccountPagination()
        while (pagination.hasMore) {
            val result = getAccountPlaylists(accountScope, pagination.requireNextPage())
            pagination = pagination.advance(result)
            result.items.firstOrNull { it.listId == listId }?.let { return it }
        }
        throw IOException("当前账号列表中没有此歌单，请返回列表刷新")
    }

    suspend fun getAccountPlaylistSongs(accountScope: String, listId: String, page: Int = 1): KugouAccountPage<MediaMetadata> {
        // 先核对本人账号列表确认歌单归属，逐页只读取当前会话内已确认的账号歌单。
        val playlist = getAccountPlaylist(accountScope, listId)
        val current = accountSnapshot(accountScope)
        val result = accountPlaylistSongsPage(playlist, current, page)
        // 列表行的曲目数可能是本人副本计数，详情返回的上游总数更可信，读到就回填摘要供列表复用。
        result.total?.takeIf { it > 0 && it != playlist.songCount }?.let { total ->
            accountMutex.withLock {
                if (isAccountScopeActive(accountScope)) {
                    accountPlaylists[listId]?.let { accountPlaylists[listId] = it.copy(songCount = total) }
                }
            }
        }
        checkAccountScope(accountScope)
        return result
    }

    /** 曲目来源：有全局 ID 时走公开曲目接口，否则退回同会话 cloudlist listid 详情。 */
    private data class AccountSongsSource(val gid: String?) {
        val key: String get() = gid.orEmpty()
    }

    // 收藏歌单的曲目属于原作者歌单（list_create_gid），本人列表行只是指向它的副本，副本自身 gid 通常没有曲目。
    // 自建与默认歌单仍只走同会话 cloudlist 详情，保持既有账号内边界不变。
    private suspend fun accountPlaylistSongsPage(
        playlist: KugouAccountPlaylist,
        current: KugouSession,
        page: Int,
    ): KugouAccountPage<MediaMetadata> {
        val sources = buildList {
            if (playlist.isCollected) {
                add(AccountSongsSource(playlist.globalId.takeIf(String::isNotBlank)))
                add(AccountSongsSource(playlist.ownGlobalId.takeIf(String::isNotBlank)))
            }
            add(AccountSongsSource(null))
        }.distinctBy { it.key }
        val resolved = accountMutex.withLock { accountSongsSources[playlist.listId] }
        // 后续分页只认已定位的来源，避免同一歌单的不同页混用两份曲目。
        val ordered = if (page <= 1) sources
        else listOf(sources.firstOrNull { it.key == resolved } ?: sources.first())
        // 整页都是失效条目时页长仍有效，先留作兜底，继续尝试其他来源能否解析出歌曲。
        var partial: KugouAccountPage<MediaMetadata>? = null
        var empty: KugouAccountPage<MediaMetadata>? = null
        var failure: Exception? = null
        ordered.forEach { source ->
            val result = try {
                KugouAccountPlaylistProtocol.songs(
                    if (source.gid != null) {
                        accountPlaylistRequest(
                            path = KugouAccountPlaylistProtocol.COLLECTED_SONGS_PATH,
                            current = current,
                            query = KugouAccountPlaylistProtocol.collectedSongsQuery(source.gid, page),
                            router = null,
                        )
                    } else {
                        accountPlaylistRequest(
                            path = KugouAccountPlaylistProtocol.SONGS_PATH,
                            current = current,
                            body = KugouAccountPlaylistProtocol.songsBody(current, playlist.listId, page),
                            query = KugouAccountPlaylistProtocol.accountQuery,
                        )
                    }
                )
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                // 登录失效必须立即上报；其余失败（含 listid 详情被限制）只让出当前来源继续试下一个。
                if (e is KugouApiException && e.authenticationExpired) throw e
                if (failure == null) failure = e
                null
            }
            if (result == null) return@forEach
            // 有行数也可能全部是无法解析的失效条目，按真正解析出的歌曲判断来源是否可用。
            if (result.rawCount > 0 && result.items.isNotEmpty()) {
                if (source.key != sources.first().key) {
                    accountMutex.withLock { accountSongsSources[playlist.listId] = source.key }
                }
                return result
            }
            // 空页可能只是选错了来源，先记下第一个空结果，全部候选为空时按真实空歌单返回。
            if (result.rawCount > 0) { if (partial == null) partial = result } else if (empty == null) empty = result
        }
        // 有页长就先返回它，分页能继续推进，进步的来源尝试留给后续分页。
        (partial ?: empty)?.let { fallback ->
            if (fallback.items.isEmpty() && page <= 1 && (playlist.songCount ?: 0L) > 0L) {
                AppLogManager.w(TAG, "酷狗账号歌单曲目为空但上游声明有曲目，已尝试 ${ordered.size} 个来源")
            }
            return fallback
        }
        throw failure ?: IOException("酷狗账号歌单曲目读取失败，请稍后重试")
    }

    suspend fun getAllAccountPlaylistSongs(accountScope: String, listId: String): List<MediaMetadata> {
        var pagination = KugouAccountPagination()
        val songs = mutableListOf<MediaMetadata>()
        while (pagination.hasMore) {
            currentCoroutineContext().ensureActive()
            val result = getAccountPlaylistSongs(accountScope, listId, pagination.requireNextPage())
            pagination = pagination.advance(result)
            songs.addAll(result.items)
        }
        checkAccountScope(accountScope)
        return songs
    }

    suspend fun loadHome(mode: KugouRadioMode = KugouRadioMode.HEART): KugouHomeData = coroutineScope {
        ensureDevice()
        val errors = java.util.concurrent.ConcurrentHashMap<String, String>()
        suspend fun <T> part(name: String, fallback: T, action: suspend () -> T): T = try { action() }
        catch (e: CancellationException) { throw e } catch (e: Exception) { errors[name] = e.message ?: "加载失败"; fallback }
        val radio = async { if (!session.loggedIn) emptyList() else part("radio", emptyList()) { radioSongs(mode) } }
        val daily = async { if (!session.loggedIn) emptyList() else part("daily", emptyList()) {
            val data = api.request("/everyday_song_recommend", query = mapOf("platform" to "ios"), post = true, router = "everydayrec.service.kugou.com").obj("data")
            KugouParser.dailySongs(data)
        } }
        val playlists = async { part("playlists", emptyList()) { getPlaylists().collections.take(6) } }
        val ranks = async { part("ranks", emptyList()) { getRanks().take(3).map { it.copy(songs = getCollectionSongs(KugouCollectionType.RANK, it.id).songs.take(3)) } } }
        val news = async { part("new", emptyList()) {
            val response = api.request("/musicadservice/container/v1/newsong_publish", body = buildJsonObject { put("rank_id", 21608); put("userid", session.userId); put("page", 1); put("pagesize", 6); put("tags", JsonArray(emptyList())) })
            val rows = (response["data"] as? JsonArray)?.mapNotNull { it as? JsonObject }
                ?: response.obj("data").rows("songs", "songlist", "list", "info")
            KugouParser.songs(rows).take(6)
        } }
        KugouHomeData(radio.await(), daily.await(), playlists.await(), ranks.await(), news.await(), errors.toMap())
    }
    suspend fun radioSongs(mode: KugouRadioMode = KugouRadioMode.HEART): List<MediaMetadata> {
        requireAccount(); ensureDevice()
        val (expected, current) = accountMutex.withLock {
            check(session.loggedIn && mutableState.value.status == KugouAccountStatus.SIGNED_IN) { "请前往设置登录酷狗账号" }
            version.value to session
        }
        // body、签名参数和请求头必须使用同一账号快照，不能在请求途中混入新账号。
        val body = KugouRadioProtocol.body(current, api.serverNow, mode)
        val data = api.request(KugouRadioProtocol.PATH, body = body, router = KugouRadioProtocol.ROUTER, sessionOverride = current).obj("data")
        checkVersion(expected)
        val songs = KugouParser.songs(data.rows("song_list", "songs", "songlist", "list"))
        checkVersion(expected)
        return songs
    }
    suspend fun searchSongs(query: String, page: Int = 1): KugouSongPage {
        requireAccount(); ensureDevice()
        val response = api.request("/v3/search/song", query = searchQuery(query, page), router = "complexsearch.kugou.com")
        return KugouParser.page(response, page, 15, "lists", "info")
    }
    suspend fun searchPlaylists(query: String, page: Int = 1): KugouCollectionPage {
        requireAccount(); ensureDevice()
        val data = api.request("/v1/search/special", query = searchQuery(query, page), router = "complexsearch.kugou.com").obj("data")
        val rows = data.rows("lists", "info")
        val total = data.number("total")
        return KugouCollectionPage(rows.mapNotNull(KugouParser::playlist), total?.let { page.toLong() * 15 < it } ?: (rows.size >= 15))
    }
    private fun searchQuery(query: String, page: Int): Map<String, String> {
        require(query.isNotBlank() && page > 0) { "请输入搜索关键词" }
        return mapOf("albumhide" to "0", "iscorrection" to "1", "keyword" to query.trim(), "nocollect" to "0", "page" to page.toString(), "pagesize" to "15", "platform" to "AndroidFilter")
    }
    suspend fun getPlaylists(page: Int = 1): KugouCollectionPage {
        ensureDevice()
        val time = (api.serverNow / 1000).toString()
        val body = buildJsonObject {
            put("appid", 3116); put("mid", session.mid); put("clientver", 11440); put("platform", "android")
            put("clienttime", time); put("userid", session.userId); put("module_id", 1); put("page", page); put("pagesize", 15)
            put("key", KugouCrypto.parameterKey(time)); put("special_recommend", buildJsonObject {
                put("withtag", 1); put("withsong", 0); put("sort", 1); put("ugc", 1); put("is_selected", 0)
                put("withrecommend", 1); put("area_code", 1); put("categoryid", 0)
            }); put("req_multi", 1); put("retrun_min", 5); put("return_special_falg", 1)
        }
        val data = api.request("/v2/special_recommend", body = body, router = "specialrec.service.kugou.com").obj("data")
        val rows = data.rows("special_list", "lists")
        return KugouCollectionPage(rows.mapNotNull(KugouParser::playlist), rows.size >= 15)
    }
    suspend fun getRanks(): List<KugouCollection> {
        ensureDevice()
        return api.request("/ocean/v6/rank/list", query = mapOf("plat" to "2", "withsong" to "0", "parentid" to "0")).obj("data").rows("info", "list").mapNotNull(KugouParser::rank)
    }
    suspend fun getCollectionSongs(type: KugouCollectionType, id: String, page: Int = 1): KugouSongPage {
        ensureDevice()
        require(id.isNotBlank() && page > 0)
        return if (type == KugouCollectionType.RANK) {
            val body = buildJsonObject {
                put("show_portrait_mv", 1); put("show_type_total", 1); put("filter_original_remarks", 1); put("area_code", 1)
                put("pagesize", 15); put("rank_cid", 0); put("type", 1); put("page", page); put("rank_id", id)
            }
            KugouParser.page(api.request("/openapi/kmr/v2/rank/audio", body = body, extraHeaders = mapOf("kg-tid" to "369")), page, 15, "songlist", "songs")
        } else {
            val params = mapOf("area_code" to "1", "begin_idx" to ((page - 1) * 15).toString(), "plat" to "1", "type" to "1", "mode" to "1", "personal_switch" to "1", "extend_fields" to "abtags,hot_cmt,popularization", "pagesize" to "15", "global_collection_id" to id)
            KugouParser.page(api.request("/pubsongs/v2/get_other_list_file_nofilt", query = params), page, 15, "songs", "list")
        }
    }
    suspend fun getAllCollectionSongs(type: KugouCollectionType, id: String): List<MediaMetadata> {
        ensureDevice()
        val result = linkedMapOf<String, MediaMetadata>()
        val expected = version.value
        var emptyPages = 0
        for (page in 1..200) {
            val response = getCollectionSongs(type, id, page)
            checkVersion(expected)
            val previous = result.size
            response.songs.forEach { result[it.id] = it }
            emptyPages = if (result.size == previous) emptyPages + 1 else 0
            if (!response.hasMore) return result.values.toList()
            check(emptyPages < 2) { "酷狗分页没有返回新歌曲，未将不完整歌单作为全部播放" }
        }
        throw IOException("歌单超过安全加载上限，请分批播放")
    }
    suspend fun resolveStream(song: MediaMetadata, qualityOverride: String? = null): KugouResolvedStream {
        requireAccount(); ensureDevice()
        require(song.source == KUGOU_CONCEPT_SOURCE) { "不是概念版歌曲" }
        val info = song.sourceData?.let { kugouJson.parseToJsonElement(it) as? JsonObject } ?: throw IOException("歌曲缺少概念版参数")
        val hash = info.text("hash").lowercase()
        require(hash.matches(Regex("[a-f0-9]{32}")) && song.id == KUGOU_CONCEPT_ID_PREFIX + hash) { "概念版歌曲参数不正确" }
        val quality = KugouPlaybackProtocol.normalizeQuality(qualityOverride ?: context.dataStore.get(KugouPlaybackQualityKey, KugouPlaybackProtocol.DEFAULT_QUALITY))
        for (attempt in 0..1) {
            val (expected, current) = accountMutex.withLock { version.value to session }
            check(current.loggedIn && mutableState.value.status == KugouAccountStatus.SIGNED_IN) { "请前往设置登录酷狗账号" }
            val query = KugouPlaybackProtocol.query(info, current, quality)
            val response = api.request("/v5/url", query = query, router = "trackercdn.kugou.com", checkBusiness = false, sessionOverride = current)
            checkVersion(expected)
            try { api.ensureSuccess(response) } catch (e: KugouApiException) {
                if (e.authenticationExpired && attempt == 0) {
                    AppLogManager.w(TAG, "酷狗播放地址解析遇登录失效，尝试强制续期后重试")
                    renewSessionIfNeeded(force = true, expectedVersion = expected)
                    continue
                }
                if (e.authenticationExpired) accountMutex.withLock { checkVersion(expected); markExpired() }
                AppLogManager.e(TAG, "酷狗播放地址解析失败：${e.message}", e)
                throw e
            }
            val candidates = KugouPlaybackProtocol.urls(response)
            if (candidates.isEmpty()) {
                AppLogManager.w(TAG, "酷狗未返回可播放的音频地址（${KugouPlaybackProtocol.unavailable(response).message}）")
                throw KugouPlaybackProtocol.unavailable(response)
            }
            val expiry = response.number("expire", "expires", "expire_time")
            val remoteExpiry = when {
                expiry == null -> api.serverNow + TimeUnit.MINUTES.toMillis(5)
                expiry > 1_000_000_000_000L -> expiry
                expiry > 1_000_000_000L -> expiry * 1000
                else -> api.serverNow + expiry * 1000
            }
            val expiresAt = System.currentTimeMillis() + (remoteExpiry - api.serverNow).coerceAtLeast(0)
            val preview = response.number("is_free_part", "is_trial")
            val access = when (preview) { 1L -> KugouPlaybackAccess.PREVIEW; 0L -> KugouPlaybackAccess.FULL; else -> KugouPlaybackAccess.UNKNOWN }
            // 只记地址数量与试听状态，不记录 CDN 地址本身。
            AppLogManager.i(TAG, "酷狗播放地址解析成功：候选 ${candidates.size} 条，权限 ${access.name}，有效期 ${TimeUnit.MILLISECONDS.toMinutes(expiresAt - System.currentTimeMillis())} 分钟")
            return KugouResolvedStream(candidates, expiresAt, access, sessionVersion = expected)
        }
        throw IOException("酷狗账号续期后仍无法播放，请重新登录")
    }
    suspend fun resolveLyrics(song: MediaMetadata): String? {
        require(song.source == KUGOU_CONCEPT_SOURCE)
        val info = song.sourceData?.let { kugouJson.parseToJsonElement(it) as? JsonObject } ?: return null
        val response = api.request("/v1/search", host = "lyrics.kugou.com", includeAccount = false, defaults = false, checkBusiness = false,
            query = KugouLyricsProtocol.searchQuery(info.text("hash"), info.text("album_audio_id"), song.duration,
                "${song.title} ${song.artists.joinToString { it.name }}"))
        val candidate = KugouLyricsProtocol.candidate(response) ?: return null
        val body = api.request("/download", host = "lyrics.kugou.com", includeAccount = false, defaults = false, checkBusiness = false,
            query = KugouLyricsProtocol.downloadQuery(candidate))
        return KugouLyricsProtocol.decodeContent(body)
    }
}
