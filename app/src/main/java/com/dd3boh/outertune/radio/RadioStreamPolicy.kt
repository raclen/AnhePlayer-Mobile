package com.dd3boh.outertune.radio

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

internal class RadioRegionBlockedException : IOException("Radio stream is unavailable in this region")

internal class RadioInsecureRedirectException : IOException("Radio stream HTTPS downgrade rejected")

internal class RadioRedirectState(var reachedHttps: Boolean)

internal object RadioStreamPolicy : Interceptor {
    val initializeRequest = Interceptor { chain ->
        val request = chain.request()
        chain.proceed(
            request.newBuilder()
                .tag(RadioRedirectState::class.java, RadioRedirectState(request.url.isHttps))
                .build()
        )
    }

    fun prepareGlobalStation(station: RadioStation): RadioStation {
        val original = station.url.trim().toHttpUrlOrNull() ?: return station
        // StreamTheWorld 的入口会分配当前可用节点，不能一直复用目录中已解析的旧节点。
        return if (original.host == "playerservices.streamtheworld.com" &&
            original.encodedPath.startsWith("/api/livestream-redirect/") &&
            RadioBrowserClient.isSafeStreamUrl(original.toString())
        ) {
            station.copy(urlResolved = original.toString())
        } else {
            station
        }
    }

    fun restrictionMessage(error: Throwable): String? = when (
        generateSequence(error) { it.cause }
            .firstOrNull { it is RadioRegionBlockedException || it is RadioInsecureRedirectException }
    ) {
        is RadioRegionBlockedException -> "该电台限制当前网络出口所在地区，请使用电台支持地区的网络后重试"
        is RadioInsecureRedirectException -> "该电台返回了不安全的直播跳转，请检查当前网络出口或切换电台"
        else -> null
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val state = checkNotNull(request.tag(RadioRedirectState::class.java))
        checkRequest(request.url, state)
        return chain.proceed(request)
    }

    internal fun checkRequest(url: HttpUrl, state: RadioRedirectState) {
        if ((url.host == "tritondigital.com" || url.host.endsWith(".tritondigital.com")) &&
            url.encodedPath.contains("Geoblock_replacement_audio", ignoreCase = true)
        ) {
            // 地区限制返回的也可能是 200 音频，不能把它误报为直播起播成功。
            throw RadioRegionBlockedException()
        }
        // 跳转状态只属于当前请求；HTTP 升级后也不能再次降级为明文。
        if (state.reachedHttps && !url.isHttps) {
            throw RadioInsecureRedirectException()
        }
        state.reachedHttps = state.reachedHttps || url.isHttps
    }
}
