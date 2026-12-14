package com.dd3boh.outertune.radio

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal object RadioBrowserClient {
    private const val TAG = "RadioBrowserClient"
    private const val USER_AGENT = "AnhePlayer-Mobile/2.0 (Android)"
    const val DEFAULT_PAGE_SIZE = 40

    private val mirrorHostPattern = Regex("^[a-z0-9.-]+\\.api\\.radio-browser\\.info$", RegexOption.IGNORE_CASE)

    private val defaultMirrors = listOf(
        "https://de1.api.radio-browser.info",
        "https://nl1.api.radio-browser.info",
        "https://at1.api.radio-browser.info",
        "https://fi1.api.radio-browser.info",
        "https://all.api.radio-browser.info",
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var preferredBaseUrl: String = defaultMirrors.first()

    @Volatile
    private var discoveredMirrors: List<String> = emptyList()

    @Volatile
    private var discoveryExpiresAt: Long = 0L

    @Serializable
    private data class ServerItem(val name: String = "")

    private data class DirectoryResponse(val body: String, val canCache: Boolean)

    fun isSafeStreamUrl(url: String): Boolean {
        val parsed = url.trim().toHttpUrlOrNull() ?: return false
        return (parsed.isHttps || parsed.scheme == "http") &&
            parsed.username.isEmpty() &&
            parsed.password.isEmpty()
    }

    fun canPlayGlobal(station: RadioStation): Boolean {
        if (!station.stationUuid.isRadioStationUuid()) return false
        return isSafeStreamUrl(station.playUrl) || (station.requiresStreamLookup && station.lastCheckOk == 1)
    }

    fun stationSearchUrl(
        baseUrl: String = defaultMirrors.first(),
        countryCode: String? = null,
        language: String? = null,
        bitrateKey: String? = null,
        tag: String? = null,
        query: String? = null,
        limit: Int = DEFAULT_PAGE_SIZE,
        order: String = "clickcount",
        offset: Int = 0,
    ): HttpUrl {
        require(limit > 0 && offset >= 0)
        val (bitrateMin, bitrateMax) = RadioConstants.getBitrateRange(bitrateKey)
        val builder = "$baseUrl/json/stations/search".toHttpUrl().newBuilder()
            .addQueryParameter("hidebroken", "true")
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("order", order)
        if (order != "random") {
            builder.addQueryParameter("reverse", "true")
        }
        val normalizedCountry = RadioConstants.normalizeCountryCode(countryCode)
        if (normalizedCountry.isNotEmpty()) {
            builder.addQueryParameter("countrycode", normalizedCountry)
        }
        val normalizedLanguage = RadioConstants.normalizeLanguage(language)
        if (normalizedLanguage.isNotEmpty()) {
            builder.addQueryParameter("language", normalizedLanguage)
        }
        tag?.trim()?.takeIf { it.isNotEmpty() }?.let {
            builder.addQueryParameter("tag", it.lowercase())
        }
        if (bitrateMin != null) {
            builder.addQueryParameter("bitrateMin", bitrateMin.toString())
        }
        if (bitrateMax != null) {
            builder.addQueryParameter("bitrateMax", bitrateMax.toString())
        }
        query?.trim()?.take(120)?.takeIf { it.isNotEmpty() }?.let {
            builder.addQueryParameter("name", it)
        }
        return builder.build()
    }

    fun stationLookupUrl(baseUrl: String = defaultMirrors.first(), uuid: String): HttpUrl =
        "$baseUrl/json/stations/byuuid".toHttpUrl().newBuilder()
            .addQueryParameter("uuids", uuid)
            .build()

    fun parseStationPage(
        body: String,
        offset: Int,
        limit: Int,
        canCache: Boolean = true,
    ): RadioStationPage {
        val rawStations = json.decodeFromString<List<RadioStation>>(body)
        if (rawStations.isNotEmpty() && rawStations.none { it.stationUuid.isRadioStationUuid() }) {
            throw IOException("电台目录响应格式无效")
        }
        val valid = rawStations
            .take(limit)
            .filter { station ->
                station.stationUuid.isRadioStationUuid() &&
                    station.lastCheckOk == 1 &&
                    isSafeStreamUrl(station.playUrl)
            }
            .let(RadioStationDeduplicator::deduplicate)
        // 偏移量和末页判定必须依据原始条数，不能使用过滤、去重后的数量。
        val rawCount = rawStations.size.coerceAtMost(limit)
        return RadioStationPage(
            stations = valid,
            nextOffset = offset + rawCount,
            hasMore = rawStations.size >= limit,
            canCache = canCache,
        )
    }

    suspend fun fetchStations(
        countryCode: String? = null,
        language: String? = null,
        bitrateKey: String? = null,
        tag: String? = null,
        query: String? = null,
        offset: Int = 0,
        limit: Int = DEFAULT_PAGE_SIZE,
    ): RadioStationPage = requestWithMirrors(
        buildUrl = { base ->
            stationSearchUrl(
                baseUrl = base,
                countryCode = countryCode,
                language = language,
                bitrateKey = bitrateKey,
                tag = tag,
                query = query,
                limit = limit,
                offset = offset,
            )
        },
        parse = { response -> parseStationPage(response.body, offset, limit, response.canCache) },
    )

    suspend fun resolveStreamByUuid(uuid: String): RadioStation? {
        if (!uuid.isRadioStationUuid()) return null
        return requestWithMirrors(
            buildUrl = { base -> stationLookupUrl(base, uuid) },
            parse = { response ->
                val list = json.decodeFromString<List<RadioStation>>(response.body)
                list.firstOrNull {
                    it.stationUuid.equals(uuid, ignoreCase = true) &&
                        it.lastCheckOk == 1 &&
                        isSafeStreamUrl(it.playUrl)
                }
            },
        )
    }

    internal fun canCacheDirectory(response: Response): Boolean = with(response.cacheControl) {
        !noStore && !noCache && !mustRevalidate
    }

    private fun candidateMirrors(): List<String> =
        (listOf(preferredBaseUrl) + discoveredMirrors + defaultMirrors).distinct()

    private suspend fun discoverMirrorsIfNeeded() {
        val now = System.currentTimeMillis()
        if (now < discoveryExpiresAt) return
        try {
            val request = Request.Builder()
                .url("${defaultMirrors.last()}/json/servers")
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .build()
            val response = requestBody(request)
            val servers = json.decodeFromString<List<ServerItem>>(response.body)
                .map { it.name.trim() }
                .filter { mirrorHostPattern.matches(it) }
                .distinct()
                .take(6)
                .map { "https://$it" }
            if (servers.isNotEmpty()) {
                discoveredMirrors = servers
                discoveryExpiresAt = now + 60 * 60 * 1000L
                return
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 发现接口失败时退回默认镜像并短时间退避。
        }
        discoveryExpiresAt = now + 2 * 60 * 1000L
    }

    private suspend fun <T> requestWithMirrors(
        buildUrl: (String) -> HttpUrl,
        parse: (DirectoryResponse) -> T,
    ): T = withContext(Dispatchers.IO) {
        discoverMirrorsIfNeeded()
        var lastException: Exception? = null
        for (baseUrl in candidateMirrors()) {
            try {
                val request = Request.Builder()
                    .url(buildUrl(baseUrl))
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .build()
                val result = parse(requestBody(request))
                preferredBaseUrl = baseUrl
                return@withContext result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastException = e
                Log.w(TAG, "Radio browser request failed: ${e.javaClass.simpleName}")
            }
        }
        throw IOException("暂时无法连接全球电台目录，请稍后重试", lastException)
    }

    private suspend fun requestBody(request: Request): DirectoryResponse = suspendCancellableCoroutine { continuation ->
        val call = httpClient.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        if (!it.isSuccessful) throw IOException("HTTP ${it.code}")
                        DirectoryResponse(it.body.string(), canCacheDirectory(it))
                    }
                    if (continuation.isActive) continuation.resume(result)
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        })
    }
}
