package com.dd3boh.outertune.source.lx

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import android.util.Log
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.dd3boh.outertune.BuildConfig
import com.dd3boh.outertune.constants.LxActiveSourceIdKey
import com.dd3boh.outertune.constants.LxDismissedUpdateAlertsKey
import com.dd3boh.outertune.constants.LxSourceListKey
import com.dd3boh.outertune.constants.LxSourceNameKey
import com.dd3boh.outertune.constants.LxSourceSelectionRevisionKey
import com.dd3boh.outertune.constants.LxSourceQualityKey
import com.dd3boh.outertune.constants.LxSourceScriptKey
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.playback.hasExplicitQualityMetadata
import com.dd3boh.outertune.playback.qmc.QmcFormatDetector
import com.dd3boh.outertune.playback.qmc.QmcMemoryKeyStore
import com.dd3boh.outertune.playback.withoutQualityRestrictions
import com.dd3boh.outertune.utils.dataStore
import com.whl.quickjs.android.QuickJSLoader
import com.whl.quickjs.wrapper.QuickJSContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.MediaType
import okhttp3.MultipartBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object LxSourceRuntime {
    private const val TAG = "LxSourceRuntime"
    private const val DEFAULT_QUALITY = "320k"
    private const val HTTP_DEFAULT_TIMEOUT_MS = 15_000L
    private const val HTTP_MAX_TIMEOUT_MS = 60_000L
    private const val HTTP_MAX_BODY_BYTES = 2L * 1024 * 1024
    private const val EXTRA_REQUEST_TIMEOUT_MS = 15_000L
    private const val INITIALIZATION_TIMEOUT_MS = 15_000L
    private const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private lateinit var appContext: Context
    private val httpClient = OkHttpClient.Builder()
        .readTimeout(HTTP_MAX_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .writeTimeout(HTTP_MAX_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()
    private val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runtimes = mutableMapOf<String, ScriptRuntime>()
    private var defaultHash: String? = null
    private var playbackHash: String? = null
    private val selectionEpoch = AtomicLong()
    private val _updateAlerts = MutableStateFlow<Map<String, LxUpdateAlert>>(emptyMap())
    val updateAlerts: StateFlow<Map<String, LxUpdateAlert>> = _updateAlerts.asStateFlow()
    private val _pendingUpdateQueue = MutableStateFlow<List<LxUpdateAlert>>(emptyList())
    val pendingUpdateQueue: StateFlow<List<LxUpdateAlert>> = _pendingUpdateQueue.asStateFlow()
    private val updateCheckLock = Any()
    private var updateCheckSession: Any? = null
    private var updateCheckEpoch: Long? = null
    private val notifiedUpdates = mutableMapOf<String, String>()

    internal data class SourceSnapshot(
        val sources: List<LxSourceItem>,
        val activeId: String,
        val revision: Long,
        internal val epoch: Long = 0,
    )

    /** 点击时立即作废旧保存；持久化 revision 由设置的原子 edit 更新。 */
    fun beginManualSourceChange() {
        synchronized(updateCheckLock) {
            selectionEpoch.incrementAndGet()
            updateCheckEpoch = null
            _updateAlerts.value = emptyMap()
            _pendingUpdateQueue.value = emptyList()
        }
    }

    internal suspend fun sourceSnapshot(): SourceSnapshot {
        check(::appContext.isInitialized) { "洛雪音源运行时尚未初始化" }
        while (true) {
            currentCoroutineContext().ensureActive()
            val epoch = selectionEpoch.get()
            val settings = appContext.dataStore.data.first()
            if (selectionEpoch.get() != epoch) continue
            val sources = orderedSources(settings)
            synchronized(this) {
                defaultHash = sources.firstOrNull()?.script?.sha256()
                pruneRuntimes()
            }
            return SourceSnapshot(sources, settings[LxActiveSourceIdKey].orEmpty(),
                settings[LxSourceSelectionRevisionKey] ?: 0L, epoch)
        }
    }

    private fun orderedSources(settings: Preferences): List<LxSourceItem> = LxSourceSelection.orderedSources(settings)

    private fun matchesSnapshot(settings: Preferences, snapshot: SourceSnapshot): Boolean =
        selectionEpoch.get() == snapshot.epoch &&
            LxSourceSelection.matches(settings, snapshot.sources, snapshot.activeId, snapshot.revision)

    internal suspend fun isSnapshotCurrent(snapshot: SourceSnapshot): Boolean =
        matchesSnapshot(appContext.dataStore.data.first(), snapshot)

    internal suspend fun promoteDefault(snapshot: SourceSnapshot, item: LxSourceItem, stillCurrent: () -> Boolean): Boolean {
        var saved = false
        appContext.dataStore.edit { settings ->
            // Media3 归属与赋值在同一主线程片段，不从 DataStore 工作线程访问播放器。
            withContext(Dispatchers.Main) {
                if (!matchesSnapshot(settings, snapshot) || !stillCurrent() ||
                    snapshot.sources.none { it.id == item.id && it.script == item.script }) return@withContext
                settings[LxActiveSourceIdKey] = item.id
                settings[LxSourceScriptKey] = item.script
                settings[LxSourceNameKey] = item.name
                settings[LxSourceSelectionRevisionKey] = snapshot.revision + 1L
                saved = true
            }
        }
        if (saved) synchronized(this) {
            defaultHash = item.script.sha256()
            pruneRuntimes()
        }
        return saved
    }

    internal suspend fun supportedPlaybackSources(item: LxSourceItem): Set<String> =
        withScript(item.script, playback = true) { _, instance -> instance.capabilities.await() }

    /** 仅读取已预热的当前音源音质声明，避免界面点击时阻塞等待。 */
    internal fun cachedDeclaredQualitiesForSource(source: String?): List<String>? {
        val normalized = source?.takeIf { it.isNotBlank() } ?: return null
        val hash = synchronized(this) { defaultHash } ?: return null
        return synchronized(this) { runtimes[hash]?.declaredQualitiesSnapshot }?.get(normalized)
    }

    /** 读取当前激活音源声明的可选音质列表（超时或未导入返回 null）。 */
    internal suspend fun declaredQualitiesForSource(source: String?, timeoutMs: Long = 1_500L): List<String>? {
        val normalized = source?.takeIf { it.isNotBlank() } ?: return null
        cachedDeclaredQualitiesForSource(normalized)?.let { return it }
        if (!::appContext.isInitialized) return null
        val script = runCatching { getActiveScript() }.getOrNull() ?: return null
        return runCatching {
            withTimeoutOrNull(timeoutMs) {
                withScript(script) { _, instance -> instance.declaredQualities.await()[normalized] }
            }
        }.getOrNull()
    }

    internal suspend fun resolveForSource(metadata: MediaMetadata, item: LxSourceItem): String =
        resolveAudioWithScript(metadata, null, item.script, playback = true).url

    @Synchronized
    fun releasePlaybackSources() {
        playbackHash = null
        pruneRuntimes()
    }

    /** 调用者持有租约，换默认/取消试播只清理无人使用的非默认实例。 */
    private fun pruneRuntimes() {
        val idle = runtimes.values.filter { it.owners == 0 &&
            (it.closed || it.hash != defaultHash && it.hash != playbackHash) }
        idle.forEach { runtimes.remove(it.hash); it.close() }
    }

    private suspend fun <T> withScript(script: String, playback: Boolean = false,
        block: suspend (LxBridgeDispatcher, ScriptRuntime) -> T): T = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val instance = synchronized(this@LxSourceRuntime) {
            val hash = script.sha256()
            if (playback) playbackHash = hash
            val current = runtimeFor(script, hash)
            current.owners++
            pruneRuntimes()
            current
        }
        try {
            val bridge = withTimeout(INITIALIZATION_TIMEOUT_MS) {
                val loaded = instance.ready.await()
                instance.capabilities.await()
                loaded
            }
            block(bridge, instance)
        } finally {
            synchronized(this@LxSourceRuntime) { instance.owners--; pruneRuntimes() }
        }
    }

    private class ScriptRuntime(val hash: String) {
        @Volatile var updateAlertPayload: JsonObject? = null
        val thread = HandlerThread("LxSourceRuntime").apply { start() }
        val handler = Handler(thread.looper)
        val ready = CompletableDeferred<LxBridgeDispatcher>()
        val capabilities = CompletableDeferred<Set<String>>()
        val declaredQualities = CompletableDeferred<Map<String, List<String>>>()
        @Volatile var declaredQualitiesSnapshot: Map<String, List<String>>? = null
        var owners = 0
        // QuickJS 的创建和销毁只在所属线程；停用时可先关闭已发布的回调分发器。
        var context: QuickJSContext? = null
        @Volatile var bridge: LxBridgeDispatcher? = null
        @Volatile var closed = false

        fun close() {
            if (closed) return
            closed = true
            ready.completeExceptionally(IllegalStateException("洛雪音源已切换"))
            capabilities.completeExceptionally(IllegalStateException("洛雪音源已切换"))
            declaredQualities.completeExceptionally(IllegalStateException("洛雪音源已切换"))
            bridge?.close()
            if (!handler.post(::releaseOnRuntimeThread)) thread.quitSafely()
        }

        fun releaseOnRuntimeThread() {
            bridge?.close()
            bridge = null
            runCatching { context?.destroy() }
                .onFailure { Log.w(TAG, "销毁洛雪音源运行时失败：${it.javaClass.simpleName}") }
            context = null
            thread.quitSafely()
        }
    }

    fun initialize(context: Context) {
        appContext = context.applicationContext
    }

    /** 更新提示由导入音源页面持有，旧页面退出不能清掉新页面的会话。 */
    fun beginUpdateCheckSession(session: Any) = synchronized(updateCheckLock) {
        updateCheckSession = session
        updateCheckEpoch = null
        notifiedUpdates.clear()
        _updateAlerts.value = emptyMap()
        _pendingUpdateQueue.value = emptyList()
    }

    fun endUpdateCheckSession(session: Any) = synchronized(updateCheckLock) {
        if (updateCheckSession === session) {
            updateCheckSession = null
            updateCheckEpoch = null
            notifiedUpdates.clear()
            _updateAlerts.value = emptyMap()
            _pendingUpdateQueue.value = emptyList()
        }
    }

    /** 只由页面协程调用，配置保存后检查；取消不影响正在播放或下载的共享实例。 */
    suspend fun checkActiveSourceUpdates(session: Any) {
        if (!::appContext.isInitialized) return
        try {
            val snapshot = sourceSnapshot()
            val active = snapshot.sources.firstOrNull() ?: return
            currentCoroutineContext().ensureActive()
            synchronized(updateCheckLock) {
                if (updateCheckSession !== session || selectionEpoch.get() != snapshot.epoch) return
                updateCheckEpoch = snapshot.epoch
            }
            withScript(active.script) { _, instance ->
                // 播放可能已经初始化脚本，重用其通知，避免为检查更新重复执行脚本。
                instance.updateAlertPayload?.let { publishUpdateAlert(instance.hash, it, session, snapshot.epoch) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w(TAG, "洛雪音源更新检查失败：" + error.javaClass.simpleName)
        }
    }

    fun dismissUpdatePrompt(sourceId: String) = synchronized(updateCheckLock) {
        _pendingUpdateQueue.value = _pendingUpdateQueue.value.filterNot { it.sourceId == sourceId }
    }

    fun clearSourceUpdateAlert(sourceId: String) = synchronized(updateCheckLock) {
        _updateAlerts.value = _updateAlerts.value - sourceId
        notifiedUpdates.remove(sourceId)
        dismissUpdatePrompt(sourceId)
    }

    suspend fun isUpdateAlertDismissed(alert: LxUpdateAlert): Boolean {
        if (!::appContext.isInitialized) return false
        val settings = appContext.dataStore.data.first()
        return readDismissedAlerts(settings)[alert.sourceId] == alert.fingerprint
    }

    suspend fun setUpdateAlertDismissed(alert: LxUpdateAlert, dismissed: Boolean) {
        if (!::appContext.isInitialized) return
        appContext.dataStore.edit { settings ->
            val next = readDismissedAlerts(settings).toMutableMap()
            if (dismissed) {
                next[alert.sourceId] = alert.fingerprint
            } else {
                next.remove(alert.sourceId)
            }
            if (next.isEmpty()) {
                settings.remove(LxDismissedUpdateAlertsKey)
            } else {
                settings[LxDismissedUpdateAlertsKey] = lxJson.encodeToString(next)
            }
        }
    }

    /** 先在独立 QuickJS 运行时验证新脚本，再原位替换目标音源并清除旧更新提示。 */
    suspend fun replaceSourceFromScript(
        targetSourceId: String,
        newScript: String,
        hintUrlOrName: String = "",
        sourceUrl: String? = null,
    ): Result<LxSourceItem> = withContext(Dispatchers.IO) {
        check(::appContext.isInitialized) { "洛雪音源运行时尚未初始化" }
        beginManualSourceChange()
        runCatching {
            val precheck = LxSourceSelection.replaceSource(
                current = LxSourceSelection.readSources(appContext.dataStore.data.first()),
                targetSourceId = targetSourceId,
                newScript = newScript,
                hintUrlOrName = hintUrlOrName,
                sourceUrl = sourceUrl,
            ).getOrThrow()

            // 先验证新脚本能正常初始化并声明能力，失败不覆盖现有可用音源
            withScript(precheck.second.script) { _, _ -> }

            lateinit var replacedItem: LxSourceItem
            var wasActive = false
            appContext.dataStore.edit { settings ->
                val current = LxSourceSelection.readSources(settings)
                val (updatedList, updatedItem) = LxSourceSelection.replaceSource(
                    current = current,
                    targetSourceId = targetSourceId,
                    newScript = newScript,
                    hintUrlOrName = hintUrlOrName,
                    sourceUrl = sourceUrl,
                ).getOrThrow()
                replacedItem = updatedItem
                val activeId = settings[LxActiveSourceIdKey].orEmpty()
                wasActive = activeId == targetSourceId || (activeId.isBlank() && current.firstOrNull()?.id == targetSourceId)
                settings[LxSourceListKey] = lxJson.encodeToString(updatedList)
                if (wasActive) {
                    settings[LxActiveSourceIdKey] = updatedItem.id
                    settings[LxSourceScriptKey] = updatedItem.script
                    settings[LxSourceNameKey] = updatedItem.name
                }
                settings[LxSourceSelectionRevisionKey] = (settings[LxSourceSelectionRevisionKey] ?: 0L) + 1L
                val dismissed = readDismissedAlerts(settings).toMutableMap()
                if (dismissed.remove(targetSourceId) != null) {
                    if (dismissed.isEmpty()) settings.remove(LxDismissedUpdateAlertsKey)
                    else settings[LxDismissedUpdateAlertsKey] = lxJson.encodeToString(dismissed)
                }
            }

            if (wasActive) {
                synchronized(this@LxSourceRuntime) {
                    defaultHash = replacedItem.script.sha256()
                    pruneRuntimes()
                }
            }
            clearSourceUpdateAlert(targetSourceId)
            replacedItem
        }
    }

    private fun readDismissedAlerts(settings: Preferences): Map<String, String> {
        val raw = settings[LxDismissedUpdateAlertsKey]?.takeIf { it.isNotBlank() } ?: return emptyMap()
        return runCatching { lxJson.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

    internal data class ResolvedAudio(
        val url: String,
        val quality: String,
        val ekey: String? = null,
        val reportedQuality: String? = null,
    )

    internal class AutomaticDownloadSource(
        val declaredQualities: List<String>?,
        val resolve: suspend (String) -> ResolvedAudio,
    )

    /** 从同一份脚本读取声明并逐档解析；切换默认源不会改变正在下载的歌曲所用的脚本。 */
    internal suspend fun openAutomaticDownloadSource(metadata: MediaMetadata): AutomaticDownloadSource {
        val script = requireScript()
        val platform = metadata.source ?: error("歌曲缺少洛雪来源信息")
        val declared = withScript(script) { _, instance -> instance.declaredQualities.await()[platform] }
        return AutomaticDownloadSource(declared) { quality ->
            resolveAudioWithScript(metadata, quality, script, allowAnyQualityIfUnknown = true)
        }
    }

    suspend fun resolve(metadata: MediaMetadata, qualityOverride: String? = null): String =
        resolveAudio(metadata, qualityOverride).url

    internal suspend fun resolveAudio(
        metadata: MediaMetadata,
        qualityOverride: String? = null,
        allowAnyQualityIfUnknown: Boolean = false,
    ): ResolvedAudio =
        resolveAudioWithScript(metadata, qualityOverride, requireScript(), allowAnyQualityIfUnknown = allowAnyQualityIfUnknown)

    private suspend fun resolveAudioWithScript(
        metadata: MediaMetadata,
        qualityOverride: String?,
        script: String,
        playback: Boolean = false,
        allowAnyQualityIfUnknown: Boolean = false,
    ): ResolvedAudio = withScript(script, playback) { bridge, _ ->
        check(::appContext.isInitialized) { "洛雪音源运行时尚未初始化" }

        val source = metadata.source ?: error("歌曲缺少洛雪来源信息")
        val sourceData = metadata.sourceData ?: error("歌曲缺少洛雪音源参数")
        var musicInfo = try {
            lxJson.parseToJsonElement(sourceData).jsonObject.toScriptMusicInfo()
        } catch (_: IllegalArgumentException) {
            error("歌曲的洛雪音源参数无效")
        }
        if (allowAnyQualityIfUnknown && !hasExplicitQualityMetadata(sourceData)) {
            musicInfo = musicInfo.withoutQualityRestrictions()
        }
        val quality = qualityOverride ?: appContext.dataStore.data.first()[LxSourceQualityKey] ?: DEFAULT_QUALITY
        val data = buildJsonObject {
            put("source", source)
            put("action", "musicUrl")
            put("info", buildJsonObject {
                put("type", quality)
                put("musicInfo", musicInfo)
            })
        }
        val result = withTimeout(60_000) { bridge.request(data) }
        if (result["status"]?.jsonPrimitive?.contentOrNull != "true" &&
            result["errorMessage"]?.jsonPrimitive?.contentOrNull == LxTrialAudioException.BRIDGE_ERROR
        ) throw LxTrialAudioException()
        check(result["status"]?.jsonPrimitive?.contentOrNull == "true") {
            result["errorMessage"]?.jsonPrimitive?.contentOrNull ?: "洛雪音源解析失败"
        }
        val audio = result["result"]?.jsonObject?.get("data")?.jsonObject ?: error("洛雪音源没有返回播放地址")
        val rawUrl = audio["url"]?.jsonPrimitive?.contentOrNull ?: error("洛雪音源没有返回播放地址")
        val rawEkey = (audio["ekey"] ?: audio["key"] ?: audio["ek"])?.jsonPrimitive?.contentOrNull
        val extracted = QmcFormatDetector.extractStreamMetadata(rawUrl, rawEkey)
        // 解密密钥仅派生后保存在本机进程内存，不写入任何持久化介质或日志。
        if (extracted.ekey != null) {
            QmcMemoryKeyStore.default.register(extracted.url, extracted.ekey)
        }
        val resolvedQuality = audio["type"]?.jsonPrimitive?.contentOrNull ?: quality
        ResolvedAudio(
            url = extracted.url,
            quality = resolvedQuality,
            ekey = extracted.ekey,
            reportedQuality = resolvedQuality.takeIf { audio["typeReported"]?.jsonPrimitive?.contentOrNull == "true" },
        )
    }

    /**
     * 从洛雪音源获取歌词（失败返回 null，不抛异常）
     */
    suspend fun resolveLyric(metadata: MediaMetadata): String? = withContext(Dispatchers.IO) {
        val data = requestExtra(metadata, "lyric") ?: return@withContext null
        data["lyric"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    }

    /**
     * 从洛雪音源获取封面地址（失败返回 null，不抛异常）
     */
    suspend fun resolvePic(metadata: MediaMetadata): String? = withContext(Dispatchers.IO) {
        val data = requestExtra(metadata, "pic") ?: return@withContext null
        data["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
    }

    /**
     * 通用附加信息请求（lyric / pic），任何失败都返回 null
     */
    private suspend fun requestExtra(metadata: MediaMetadata, action: String): JsonObject? {
        return try {
            if (!::appContext.isInitialized) return null
            val source = metadata.source ?: return null
            val musicInfo = metadata.sourceData?.let { lxJson.parseToJsonElement(it).jsonObject.toScriptMusicInfo() } ?: return null

            val script = getActiveScript() ?: return null
            withScript(script) { bridge, _ ->
                val data = buildJsonObject {
                    put("source", source)
                    put("action", action)
                    put("info", musicInfo)
                }
                val result = withTimeoutOrNull(EXTRA_REQUEST_TIMEOUT_MS) { bridge.request(data) }
                if (result?.get("status")?.jsonPrimitive?.contentOrNull != "true") null
                else result["result"]?.jsonObject?.get("data")?.jsonObject
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "获取洛雪附加信息失败($action): ${e.javaClass.simpleName}")
            null
        }
    }

    /** 读取用户激活的音源脚本；未导入时给出明确配置提示，不再回退内置音源 */
    private suspend fun requireScript(): String =
        getActiveScript()
            ?: error("尚未导入洛雪音源，请前往「设置 → 洛雪音源」导入音源脚本")

    /** 获取当前激活的音源脚本，优先从多音源列表读取激活项，平滑回退单音源键 */
    private suspend fun getActiveScript(): String? = sourceSnapshot().sources.firstOrNull()?.script

    @Synchronized
    private fun runtimeFor(script: String, hash: String): ScriptRuntime {
        runtimes[hash]?.takeIf { !it.closed }?.let { return it }
        val instance = ScriptRuntime(hash)
        runtimes[hash] = instance
        val runtimeKey = UUID.randomUUID().toString()
        val runtimeHandler = instance.handler
        // 部分音源会把脚本头部 @version 上报服务端做指纹校验，固定版本号会被判定为伪造脚本
        // （如「独家音源 v8」返回 403 脚本指纹验证失败），这里按脚本头部真实版本传入
        val scriptVersion = LxSourceNameResolver.parseMeta(script).version
            ?.takeIf { it.isNotBlank() } ?: "1.0.0"
        val posted = runtimeHandler.post {
            if (instance.closed) return@post
            try {
                QuickJSLoader.init()
                val js = QuickJSContext.create()
                instance.context = js
                val dispatcher = LxBridgeDispatcher(
                    post = runtimeHandler::post,
                    invoke = { action, data, ownerKey ->
                        js.getGlobalObject().getJSFunction("__lx_native__").call(runtimeKey, action, data, ownerKey)
                    },
                    logFailure = { action, reason, httpStatus ->
                        Log.w(TAG, "洛雪桥接失败 action=$action reason=$reason httpStatus=${httpStatus ?: "-"}")
                    },
                )
                instance.bridge = dispatcher
                if (instance.closed) return@post
                js.setConsole(object : QuickJSContext.Console {
                    override fun log(info: String) { Log.d(TAG, info) }
                    override fun info(info: String) { Log.i(TAG, info) }
                    override fun warn(info: String) { Log.w(TAG, info) }
                    override fun error(info: String) { Log.e(TAG, info) }
                })
                createNativeBridge(js, runtimeHandler, runtimeKey, hash, dispatcher) { info ->
                    if (info["status"]?.jsonPrimitive?.contentOrNull != "true") {
                        instance.capabilities.completeExceptionally(IllegalStateException("洛雪音源初始化失败"))
                        instance.declaredQualities.completeExceptionally(IllegalStateException("洛雪音源初始化失败"))
                        // native init 回调仍在执行 JS，只排队销毁，不能在当前栈内 destroy。
                        instance.close()
                    } else {
                        val sources = (info["info"] as? JsonObject)?.get("sources") as? JsonObject
                        val declaredBySource = linkedMapOf<String, List<String>>()
                        val supported = sources.orEmpty().mapNotNull { (source, value) ->
                            val details = value as? JsonObject ?: return@mapNotNull null
                            val actions = details["actions"] as? JsonArray
                            val qualitys = details["qualitys"] as? JsonArray
                            val qualityList = qualitys.orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
                            if (actions?.any { (it as? JsonPrimitive)?.contentOrNull == "musicUrl" } == true && qualityList.isNotEmpty()) {
                                val normalized = if (source == "qishui") "qs" else source
                                declaredBySource[normalized] = qualityList
                                normalized
                            } else null
                        }.toSet()
                        instance.declaredQualitiesSnapshot = declaredBySource
                        instance.capabilities.complete(supported)
                        instance.declaredQualities.complete(declaredBySource)
                    }
                }
                js.evaluate(appContext.assets.open("script/user-api-preload.js").bufferedReader().use { it.readText() })
                js.getGlobalObject().getJSFunction("lx_setup").call(
                    runtimeKey, "outertune_lx", "AnhePlayer 洛雪音源", "", scriptVersion, "", "", script
                )
                js.evaluate(script)
                instance.ready.complete(dispatcher)
            } catch (_: Throwable) {
                instance.closed = true
                instance.ready.completeExceptionally(IllegalStateException("加载洛雪音源失败"))
                instance.capabilities.completeExceptionally(IllegalStateException("加载洛雪音源失败"))
                instance.declaredQualities.completeExceptionally(IllegalStateException("加载洛雪音源失败"))
                instance.releaseOnRuntimeThread()
            }
        }
        if (!posted) instance.close()
        return instance
    }

    private fun createNativeBridge(js: QuickJSContext, runtimeHandler: Handler, runtimeKey: String, scriptHash: String,
        bridge: LxBridgeDispatcher, onInit: (JsonObject) -> Unit) {
        js.getGlobalObject().setProperty("__lx_native_call__") { args ->
            if (args[0] == runtimeKey) handleScriptAction(args[1] as String, args[2] as String, scriptHash, bridge, onInit)
            null
        }
        js.getGlobalObject().setProperty("__lx_native_call__set_timeout") { args ->
            val id = args[0].toString()
            val delay = (args[1] as Number).toLong()
            val ownerKey = args.getOrNull(2) as? String
            check(runtimeHandler.postDelayed({ bridge.dispatch("__set_timeout__", id, ownerKey) }, delay))
            null
        }
        js.getGlobalObject().setProperty("__lx_native_call__utils_str2b64") { args ->
            Base64.encodeToString((args[0] as String).toByteArray(), Base64.NO_WRAP)
        }
        js.getGlobalObject().setProperty("__lx_native_call__utils_b642buf") { args ->
            Base64.decode(args[0] as String, Base64.NO_WRAP).joinToString(prefix = "[", postfix = "]") { (it.toInt() and 0xff).toString() }
        }
        js.getGlobalObject().setProperty("__lx_native_call__utils_str2md5") { args ->
            val decoded = URLDecoder.decode(args[0] as String, StandardCharsets.UTF_8.name())
            MessageDigest.getInstance("MD5").digest(decoded.toByteArray()).joinToString("") { "%02x".format(it) }
        }
        js.getGlobalObject().setProperty("__lx_native_call__utils_aes_encrypt") { args ->
            aesEncrypt(args[0] as String, args[1] as String, args[2] as String, args[3] as String)
        }
        js.getGlobalObject().setProperty("__lx_native_call__utils_rsa_encrypt") { "" }
    }

    private fun handleScriptAction(action: String, data: String, scriptHash: String,
        bridge: LxBridgeDispatcher, onInit: (JsonObject) -> Unit) {
        val payload = runCatching { lxJson.parseToJsonElement(data) }.getOrNull() ?: return
        when (action) {
            "request" -> (payload as? JsonObject)?.let { executeHttpRequest(it, bridge) }
            "cancelRequest" -> (payload as? JsonPrimitive)?.contentOrNull?.let(bridge::cancelHttpCall)
            "response" -> (payload as? JsonObject)?.let(bridge::respond)
            "init" -> (payload as? JsonObject)?.let(onInit)
            "showUpdateAlert" -> (payload as? JsonObject)?.let { onScriptUpdateAlert(scriptHash, it) }
            "log" -> Log.d(TAG, data)
        }
    }

    private fun onScriptUpdateAlert(scriptHash: String, payload: JsonObject) {
        // 脚本可在播放初始化时自行报告更新；先记在实例内，页面外不排队、不弹框。
        synchronized(this) { runtimes[scriptHash]?.updateAlertPayload = payload }
        val (session, epoch) = synchronized(updateCheckLock) {
            val session = updateCheckSession ?: return
            val epoch = updateCheckEpoch ?: return
            session to epoch
        }
        runtimeScope.launch {
            try {
                publishUpdateAlert(scriptHash, payload, session, epoch)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "洛雪音源更新提示读取失败：" + error.javaClass.simpleName)
            }
        }
    }

    private suspend fun publishUpdateAlert(scriptHash: String, payload: JsonObject, session: Any, epoch: Long) {
        val parsed = LxSourceSelection.parseUpdateAlertPayload(payload) ?: return
        val (log, updateUrl) = parsed
        if (synchronized(updateCheckLock) {
            updateCheckSession !== session || updateCheckEpoch != epoch || selectionEpoch.get() != epoch
        }) return
        val settings = appContext.dataStore.data.first()
        val ordered = LxSourceSelection.orderedSources(settings)
        val matched = ordered.firstOrNull { it.script.sha256() == scriptHash } ?: return
        val sourceId = matched.id
        val alert = LxUpdateAlert(
            sourceId = sourceId,
            sourceHash = scriptHash,
            sourceName = matched.name,
            currentVersion = matched.version,
            log = log,
            updateUrl = updateUrl,
        )
        val isActive = ordered.firstOrNull()?.id == sourceId
        val dismissed = readDismissedAlerts(settings)[sourceId] == alert.fingerprint
        synchronized(updateCheckLock) {
            // DataStore 读取期间可能已经离开页面，提交状态前再次核对会话身份。
            if (updateCheckSession !== session || updateCheckEpoch != epoch || selectionEpoch.get() != epoch) return
            _updateAlerts.value = _updateAlerts.value + (sourceId to alert)
            if (isActive && !dismissed && notifiedUpdates[sourceId] != alert.fingerprint) {
                notifiedUpdates[sourceId] = alert.fingerprint
                _pendingUpdateQueue.value = _pendingUpdateQueue.value.filterNot { it.sourceId == sourceId } + alert
            }
        }
    }

    private fun executeHttpRequest(data: JsonObject, bridge: LxBridgeDispatcher) {
        val requestKey = data["requestKey"]?.jsonPrimitive?.contentOrNull ?: return
        val ownerKey = (data["ownerKey"] as? JsonPrimitive)?.contentOrNull
        fun respond(error: String?, response: JsonObject?, httpStatus: Int? = null) {
            val payload = buildJsonObject {
                put("requestKey", requestKey)
                put("error", error)
                put("response", response ?: JsonNull)
            }
            bridge.dispatch("response", payload.toString(), ownerKey, httpStatus)
        }
        val options = data["options"] as? JsonObject ?: JsonObject(emptyMap())
        val request = try {
            val url = (data["url"] as? JsonPrimitive)?.contentOrNull ?: error("缺少 HTTP 地址")
            buildScriptHttpRequest(url, options)
        } catch (_: IllegalArgumentException) {
            respond("音源请求参数无效", null)
            return
        } catch (_: IllegalStateException) {
            respond("音源请求参数无效", null)
            return
        }
        if (BuildConfig.DEBUG) {
            Log.d(
                TAG,
                "音源 HTTP ${request.method} body=${request.body?.contentLength() ?: 0} type=${request.body?.contentType()}",
            )
        }
        val call = httpClient.newCall(request)
        call.timeout().timeout(scriptHttpTimeout(options), TimeUnit.MILLISECONDS)
        if (!bridge.trackHttpCall(requestKey, ownerKey, call)) {
            call.cancel()
            return
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!bridge.completeHttpCall(requestKey, call)) return
                respond(if (e is InterruptedIOException) "网络请求超时" else "网络请求失败", null)
            }

            override fun onResponse(call: Call, response: Response) {
                val result = try {
                    response.use {
                        val body = readScriptResponse(it.body)
                        buildJsonObject {
                            put("statusCode", it.code)
                            put("statusMessage", it.message)
                            put("headers", buildJsonObject { it.headers.forEach { header -> put(header.first, header.second) } })
                            put("body", runCatching { lxJson.parseToJsonElement(body) }.getOrElse { JsonPrimitive(body) })
                        }
                    }
                } catch (error: IOException) {
                    if (bridge.completeHttpCall(requestKey, call)) {
                        val reason = when (error) {
                            is ResponseTooLarge -> "音源响应超过 2 MiB 限制"
                            is InterruptedIOException -> "网络请求超时"
                            else -> "读取网络响应失败"
                        }
                        respond(reason, null, response.code)
                    }
                    return
                }
                if (bridge.completeHttpCall(requestKey, call)) respond(null, result, response.code)
            }
        })
    }

    internal fun scriptHttpTimeout(options: JsonObject): Long {
        val millis = (options["timeout"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
        return millis?.takeIf { it.isFinite() && it > 0 }?.toLong()?.coerceIn(1L, HTTP_MAX_TIMEOUT_MS)
            ?: HTTP_DEFAULT_TIMEOUT_MS
    }

    internal fun readScriptResponse(body: okhttp3.ResponseBody): String {
        // 同时限制已知长度和透明解压、分块传输之后的实际字节。
        if (body.contentLength() > HTTP_MAX_BODY_BYTES || body.source().request(HTTP_MAX_BODY_BYTES + 1)) {
            throw ResponseTooLarge()
        }
        return body.string()
    }

    private class ResponseTooLarge : IOException()

    /**
     * 把 lx.request 的 options 转成 OkHttp 请求。
     *
     * JS 桥接字段是 body / form / formData；保留 data 作为旧脚本兼容字段。对象 body 按 JSON 发送；
     * 字符串 body 取原始内容，避免 toString() 再包一层引号。
     */
    internal fun buildScriptHttpRequest(url: String, options: JsonObject): Request {
        val method = options["method"]?.jsonPrimitive?.contentOrNull?.uppercase() ?: "GET"
        val headers = options["headers"] as? JsonObject
        val form = options["form"] as? JsonObject
        val formData = options["formData"] as? JsonObject
        val body = options["body"] ?: options["data"]
        val builder = Request.Builder().url(url)
        var hasUserAgent = false
        headers?.forEach { (name, value) ->
            if (form == null && formData != null && name.equals("Content-Type", ignoreCase = true)) {
                return@forEach
            }
            val headerValue = (value as? JsonPrimitive)?.contentOrNull ?: return@forEach
            if (name.equals("User-Agent", ignoreCase = true)) hasUserAgent = true
            builder.addHeader(name, headerValue)
        }
        if (!hasUserAgent) builder.addHeader("User-Agent", DEFAULT_USER_AGENT)
        builder.method(method, scriptRequestBody(method, headers, form, formData, body))
        return builder.build()
    }

    private fun scriptRequestBody(
        method: String,
        headers: JsonObject?,
        form: JsonObject?,
        formData: JsonObject?,
        body: JsonElement?,
    ): RequestBody? {
        if (method == "GET" || method == "HEAD") return null
        if (form != null) {
            return FormBody.Builder().apply {
                form.forEach { (key, value) -> add(key, scriptFormValue(value)) }
            }.build()
        }
        if (formData != null) {
            return MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .apply {
                    formData.forEach { (key, value) ->
                        addFormDataPart(key, scriptFormValue(value))
                    }
                }
                .build()
        }
        return when (body) {
            null -> ByteArray(0).toRequestBody(null)
            is JsonObject, is JsonArray -> body.toString().toRequestBody(scriptContentType(headers, true))
            is JsonPrimitive -> body.contentOrNull?.toRequestBody(
                scriptContentType(headers, defaultJson = !body.isString),
            ) ?: ByteArray(0).toRequestBody(null)
        }
    }

    private fun scriptFormValue(value: JsonElement): String = when {
        value is JsonNull -> ""
        value is JsonPrimitive -> value.content
        else -> value.toString()
    }

    /** 脚本显式给了 Content-Type 就沿用；对象、数组和标量默认按 JSON，字符串默认按纯文本。 */
    private fun scriptContentType(headers: JsonObject?, defaultJson: Boolean = true): MediaType? {
        val raw = headers?.entries
            ?.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.let { (it.value as? JsonPrimitive)?.contentOrNull }
        val fallback = if (defaultJson) {
            "application/json; charset=utf-8"
        } else {
            "text/plain; charset=utf-8"
        }
        return (raw ?: fallback).toMediaTypeOrNull()
    }

    private fun String.sha256() = MessageDigest.getInstance("SHA-256")
        .digest(toByteArray()).joinToString("") { "%02x".format(it) }

    private fun aesEncrypt(data: String, key: String, iv: String, mode: String): String = runCatching {
        val transformation = if (mode.contains("cbc", true)) "AES/CBC/PKCS7Padding" else "AES/ECB/NoPadding"
        val cipher = Cipher.getInstance(transformation)
        val keySpec = SecretKeySpec(Base64.decode(key, Base64.DEFAULT), "AES")
        if (transformation.contains("CBC")) {
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, IvParameterSpec(Base64.decode(iv, Base64.DEFAULT)))
        } else cipher.init(Cipher.ENCRYPT_MODE, keySpec)
        Base64.encodeToString(cipher.doFinal(Base64.decode(data, Base64.DEFAULT)), Base64.NO_WRAP)
    }.getOrDefault("")
}
