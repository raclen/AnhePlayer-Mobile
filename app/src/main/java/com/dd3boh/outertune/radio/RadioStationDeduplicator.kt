package com.dd3boh.outertune.radio

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.text.Normalizer
import java.util.Locale

/** 全球目录展示使用；不改变电台 UUID、收藏或历史记录的身份。 */
internal object RadioStationDeduplicator {
    private const val NO_STATE = "*"

    private val volatileQueryParameters = setOf(
        "access_token", "auth", "authorization", "cachebuster", "expires", "expiry", "nonce",
        "session", "sessionid", "sig", "signature", "token",
    )

    fun deduplicate(stations: List<RadioStation>): List<RadioStation> {
        val seenUuids = mutableSetOf<String>()
        val seenStreams = mutableSetOf<String>()
        val seenRegionalNames = mutableSetOf<String>()
        return buildList {
            for (station in stations) {
                val uuidKey = station.stationUuid.trim().lowercase(Locale.ROOT).takeIf(String::isNotEmpty)
                    ?.let { "uuid:$it" }
                val streamKey = streamKey(station.playUrl)
                val nameKey = regionalNameKey(station)
                val duplicate = uuidKey?.let(seenUuids::contains) == true ||
                    streamKey?.let(seenStreams::contains) == true ||
                    nameKey?.let(seenRegionalNames::contains) == true

                // 即使当前记录已被更强键判为重复，也记住它的其它键，以覆盖不同镜像/格式之间的别名链。
                uuidKey?.let(seenUuids::add)
                streamKey?.let(seenStreams::add)
                nameKey?.let(seenRegionalNames::add)
                if (!duplicate) add(station)
            }
        }
    }

    private fun regionalNameKey(station: RadioStation): String? {
        val region = regionKey(station) ?: return null
        val state = normalizedState(station)
        val name = normalizeName(station.name).takeIf(String::isNotEmpty) ?: return null
        return "name:$region:$state:$name"
    }

    private fun regionKey(station: RadioStation): String? =
        RadioConstants.normalizeCountryCode(station.countryCode).takeIf(String::isNotEmpty)
            ?.let { "code:$it" }
            ?: station.country?.trim()?.takeIf(String::isNotEmpty)?.let(::normalizeName)?.takeIf(String::isNotEmpty)
                ?.let { "country:$it" }

    private fun normalizedState(station: RadioStation): String =
        station.state?.trim()?.takeIf(String::isNotEmpty)?.let(::normalizeName)?.takeIf(String::isNotEmpty) ?: NO_STATE

    private fun normalizeName(value: String): String {
        val tokens = Normalizer.normalize(value, Normalizer.Form.NFD)
            .lowercase(Locale.ROOT)
            .replace(Regex("\\p{M}+"), "")
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter(String::isNotEmpty)
            .toMutableList()
        // Radio Browser 常在同一台名后附加通用的 Radio 字样，例如 “LOVE 972 Radio”。
        while (tokens.lastOrNull() == "radio") tokens.removeAt(tokens.lastIndex)
        return tokens.joinToString("")
    }

    private fun streamKey(value: String): String? {
        val url = value.trim().toHttpUrlOrNull() ?: return null
        if (!url.isHttps && url.scheme != "http") return null

        val path = url.encodedPath.trimEnd('/').ifEmpty { "/" }
        val query = url.queryParameterNames.asSequence()
            .filterNot { it.lowercase(Locale.ROOT) in volatileQueryParameters }
            .flatMap { name ->
                url.queryParameterValues(name).asSequence()
                    .map { value -> "${name.lowercase(Locale.ROOT)}=${value.orEmpty()}" }
            }
            .sorted()
            .joinToString("&")
        // 根路径加上易变凭据不足以识别频道，避免把同域名下不同频道误并。
        if (path == "/" && query.isEmpty()) return null

        val port = url.port.takeUnless { it == 80 || it == 443 }?.let { ":$it" }.orEmpty()
        return "stream:${url.host.lowercase(Locale.ROOT)}$port$path" + if (query.isEmpty()) "" else "?$query"
    }
}
