package com.dd3boh.outertune.source.lx

import com.dd3boh.outertune.models.MediaMetadata
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import okio.ByteString.Companion.decodeBase64
import java.util.Locale

/**
 * 洛雪音源公开歌词与封面兜底客户端（与酷狗概念版账号体系完全隔离）。
 *
 * 当用户导入的洛雪自定义脚本仅支持 `musicUrl`、未实现 `lyric` / `pic` 时，
 * 通过各平台免登录公开接口补充歌词与封面。
 */
internal object LxMetadataClient {
    private const val TIMEOUT_MS = 10_000L
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private val client by lazy {
        HttpClient(OkHttp) {
            install(HttpTimeout) {
                requestTimeoutMillis = TIMEOUT_MS
                connectTimeoutMillis = TIMEOUT_MS
                socketTimeoutMillis = TIMEOUT_MS
            }
            defaultRequest {
                headers.append("User-Agent", USER_AGENT)
            }
        }
    }

    /** 根据歌曲来源查询公开歌词，失败或无结果返回 null。 */
    suspend fun fetchLyrics(song: MediaMetadata): String? {
        val info = song.decodeMusicInfo()
        val source = song.source ?: info?.source ?: return null
        return try {
            when (source) {
                LxSearchSource.KUWO.sourceId -> {
                    val songId = resolveKuwoId(song, info) ?: return null
                    fetchKuwoSongInfo(songId)?.let(::parseKuwoLyrics)
                }
                LxSearchSource.NETEASE.sourceId -> {
                    val songId = resolveNeteaseId(song, info) ?: return null
                    fetchNeteaseLyrics(songId)
                }
                LxSearchSource.QQ.sourceId -> {
                    val songMid = resolveQqMid(song, info) ?: return null
                    fetchQqLyrics(songMid)
                }
                LxSearchSource.KUGOU.sourceId -> {
                    val hash = resolveKugouHash(song, info).orEmpty()
                    val keyword = buildString {
                        val artist = song.artists.joinToString(" ") { it.name }.trim()
                        if (artist.isNotBlank()) append(artist).append(" - ")
                        append(song.title.trim())
                    }.trim()
                    if (hash.isBlank() && keyword.isBlank()) return null
                    fetchKugouLyrics(hash, song.duration, keyword)
                }
                else -> null
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        }
    }

    /** 根据歌曲来源查询公开封面地址，失败或无结果返回 null。 */
    suspend fun fetchCover(song: MediaMetadata): String? {
        val info = song.decodeMusicInfo()
        val source = song.source ?: info?.source ?: return null
        return fetchCover(source, info, song.sourceId ?: song.id)
    }

    /** 根据 [LxMusicInfo] 查询公开封面地址，失败或无结果返回 null。 */
    suspend fun fetchCover(info: LxMusicInfo): String? =
        fetchCover(info.source, info, info.meta.songId.ifBlank { info.songmid })

    private suspend fun fetchCover(source: String, info: LxMusicInfo?, rawId: String): String? {
        info?.meta?.picUrl?.takeIf { it.isNotBlank() }?.let { return normalizeCoverUrl(it) }
        return try {
            when (source) {
                LxSearchSource.KUWO.sourceId -> {
                    val songId = info?.meta?.songId?.takeIf { it.isNotBlank() }
                        ?: info?.songmid?.takeIf { it.isNotBlank() }
                        ?: rawId.removePrefix("kw_").takeIf { it.isNotBlank() }
                        ?: return null
                    KuwoSearchClient.loadCover(songId)
                        ?: fetchKuwoSongInfo(songId)?.let(::parseKuwoCover)
                }
                LxSearchSource.NETEASE.sourceId -> {
                    val songId = info?.musicId?.takeIf { it.isNotBlank() }
                        ?: info?.meta?.songId?.takeIf { it.isNotBlank() }
                        ?: info?.songmid?.takeIf { it.isNotBlank() }
                        ?: rawId.removePrefix("wy_").takeIf { it.isNotBlank() }
                        ?: return null
                    fetchNeteaseCover(songId)
                }
                LxSearchSource.QQ.sourceId -> {
                    val songMid = info?.mid?.takeIf { it.isNotBlank() }
                        ?: info?.songmid?.takeIf { it.isNotBlank() }
                        ?: info?.meta?.songId?.takeIf { it.isNotBlank() }
                        ?: rawId.removePrefix("tx_").takeIf { it.isNotBlank() }
                        ?: return null
                    fetchQqCover(songMid)
                }
                LxSearchSource.KUGOU.sourceId -> {
                    val hash = info?.hash?.takeIf { it.isNotBlank() }
                        ?: info?.songmid?.takeIf { it.isNotBlank() }
                        ?: info?.meta?.songId?.takeIf { it.isNotBlank() }
                        ?: rawId.removePrefix("kg_").takeIf { it.isNotBlank() }
                        ?: return null
                    fetchKugouCover(hash)
                }
                else -> null
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun fetchKuwoSongInfo(songId: String): JsonObject? {
        val response = client.get("https://m.kuwo.cn/newh5/singles/songinfoandlrc") {
            parameter("musicId", songId)
            header("Referer", "https://www.kuwo.cn/")
        }
        if (!response.status.isSuccess()) return null
        return parseJsonObject(response.body<String>())
    }

    private suspend fun fetchNeteaseLyrics(songId: String): String? {
        val response = client.get("https://music.163.com/api/song/lyric") {
            parameter("id", songId)
            parameter("lv", 1)
            parameter("kv", 1)
            parameter("tv", -1)
            header("Referer", "https://music.163.com/")
        }
        if (!response.status.isSuccess()) return null
        val root = parseJsonObject(response.body<String>()) ?: return null
        return parseNeteaseLyrics(root)
    }

    private suspend fun fetchNeteaseCover(songId: String): String? {
        val response = client.get("https://music.163.com/api/song/detail/") {
            parameter("ids", "[$songId]")
            header("Referer", "https://music.163.com/")
        }
        if (!response.status.isSuccess()) return null
        val root = parseJsonObject(response.body<String>()) ?: return null
        return parseNeteaseCover(root)
    }

    private suspend fun fetchQqLyrics(songMid: String): String? {
        val response = client.get("https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg") {
            parameter("songmid", songMid)
            parameter("format", "json")
            parameter("nobase64", 1)
            parameter("g_tk", 5381)
            header("Referer", "https://y.qq.com/")
        }
        if (!response.status.isSuccess()) return null
        val root = parseJsonObject(response.body<String>()) ?: return null
        return parseQqLyrics(root)
    }

    private suspend fun fetchQqCover(songMid: String): String? {
        val response = client.get("https://c.y.qq.com/v8/fcg-bin/fcg_play_single_song.fcg") {
            parameter("songmid", songMid)
            parameter("tpl", "yqq_song_detail")
            parameter("format", "json")
            header("Referer", "https://y.qq.com/")
        }
        if (!response.status.isSuccess()) return null
        val root = parseJsonObject(response.body<String>()) ?: return null
        return parseQqCover(root)
    }

    private suspend fun fetchKugouLyrics(hash: String, durationSeconds: Int, keyword: String): String? {
        val searchResponse = client.get("https://lyrics.kugou.com/v1/search") {
            parameter("album_audio_id", "0")
            parameter("appid", "3116")
            parameter("clientver", "11440")
            parameter("duration", (durationSeconds.coerceAtLeast(0) * 1000L).toString())
            parameter("hash", hash)
            parameter("keyword", keyword)
            parameter("lrctxt", "1")
            parameter("man", "no")
        }
        if (!searchResponse.status.isSuccess()) return null
        val searchRoot = parseJsonObject(searchResponse.body<String>()) ?: return null
        val candidate = parseKugouCandidate(searchRoot) ?: return null
        val id = candidate.text("id")
        val accesskey = candidate.text("accesskey")
        val downloadResponse = client.get("https://lyrics.kugou.com/download") {
            parameter("ver", "1")
            parameter("client", "android")
            parameter("id", id)
            parameter("accesskey", accesskey)
            parameter("fmt", "lrc")
            parameter("charset", "utf8")
        }
        if (!downloadResponse.status.isSuccess()) return null
        val downloadRoot = parseJsonObject(downloadResponse.body<String>()) ?: return null
        return decodeKugouLyricContent(downloadRoot)
    }

    private suspend fun fetchKugouCover(hash: String): String? {
        val response = client.get("https://m.kugou.com/app/i/getSongInfo.php") {
            parameter("cmd", "playInfo")
            parameter("hash", hash)
            header("Referer", "https://www.kugou.com/")
        }
        if (!response.status.isSuccess()) return null
        val root = parseJsonObject(response.body<String>()) ?: return null
        return parseKugouCover(root)
    }

    internal fun parseKuwoLyrics(root: JsonObject): String? {
        val list = root.obj("data")?.get("lrclist") as? JsonArray ?: return null
        val lines = list.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val text = decodeHtmlEntities(obj.text("lineLyric"))
            val timeSec = (obj["time"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
            if (timeSec < 0) return@mapNotNull null
            val totalCentis = kotlin.math.round(timeSec * 100.0).toLong()
            val minutes = totalCentis / 6000
            val seconds = (totalCentis % 6000) / 100
            val centis = totalCentis % 100
            String.format(Locale.US, "[%02d:%02d.%02d]%s", minutes, seconds, centis, text)
        }
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n")
    }

    internal fun parseKuwoCover(root: JsonObject): String? {
        val songInfo = root.obj("data")?.obj("songinfo") ?: return null
        val raw = songInfo.text("pic").ifBlank { songInfo.text("albumpic") }
        return normalizeCoverUrl(raw)
    }

    internal fun parseNeteaseLyrics(root: JsonObject): String? {
        val lrc = root.obj("lrc")?.text("lyric").orEmpty()
        if (lrc.isNotBlank()) return lrc
        val klyric = root.obj("klyric")?.text("lyric").orEmpty()
        if (klyric.isNotBlank()) return klyric
        return root.obj("tlyric")?.text("lyric")?.takeIf(String::isNotBlank)
    }

    internal fun parseNeteaseCover(root: JsonObject): String? {
        val song = (root["songs"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val album = song.obj("album") ?: song.obj("al") ?: return null
        return normalizeCoverUrl(album.text("picUrl"))
    }

    internal fun parseQqLyrics(root: JsonObject): String? {
        val raw = root.text("lyric")
        if (raw.isBlank()) return null
        val decoded = if (raw.contains('[') && raw.contains(']')) {
            raw
        } else {
            val cleaned = raw.replace("\n", "").replace("\r", "")
            cleaned.decodeBase64()?.toByteArray()?.toString(Charsets.UTF_8) ?: raw
        }
        return decodeHtmlEntities(decoded).takeIf(String::isNotBlank)
    }

    internal fun parseQqCover(root: JsonObject): String? {
        val song = (root["data"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val albumMid = song.obj("album")?.text("mid")?.takeIf(String::isNotBlank) ?: return null
        return "https://y.gtimg.cn/music/photo_new/T002R500x500M000$albumMid.jpg"
    }

    internal fun parseKugouCandidate(root: JsonObject): JsonObject? {
        val status = root.long("status")
        val errCode = root.long("errcode")
        val errorCode = root.long("error_code", "errorcode", "errno")
        if (status == 404L || errCode == 404L || errorCode == 404L) return null
        if (status !in setOf(1L, 200L) || errCode !in setOf(null, 0L, 200L) || errorCode !in setOf(null, 0L)) {
            return null
        }
        val candidates = (root["candidates"] as? JsonArray)
            ?: (root.obj("data")?.get("candidates") as? JsonArray)
            ?: return null
        return candidates.asSequence()
            .mapNotNull { it as? JsonObject }
            .firstOrNull { it.text("id").isNotBlank() && it.text("accesskey").isNotBlank() }
    }

    internal fun decodeKugouLyricContent(root: JsonObject): String? {
        val encoded = root.text("content").ifBlank { root.obj("data")?.text("content").orEmpty() }
        if (encoded.isBlank()) return null
        val bytes = encoded.decodeBase64()?.toByteArray() ?: return null
        return bytes.toString(Charsets.UTF_8)
            .removePrefix("\uFEFF")
            .takeIf(String::isNotBlank)
    }

    internal fun parseKugouCover(root: JsonObject): String? {
        val raw = root.text("imgUrl").ifBlank { root.text("album_img") }
        if (raw.isBlank()) return null
        return normalizeCoverUrl(raw.replace("{size}", "480"))
    }

    private fun resolveKuwoId(song: MediaMetadata, info: LxMusicInfo?): String? =
        info?.meta?.songId?.takeIf { it.isNotBlank() }
            ?: info?.songmid?.takeIf { it.isNotBlank() }
            ?: song.sourceId?.takeIf { it.isNotBlank() }
            ?: song.id.removePrefix("kw_").takeIf { it.isNotBlank() }

    private fun resolveNeteaseId(song: MediaMetadata, info: LxMusicInfo?): String? =
        info?.musicId?.takeIf { it.isNotBlank() }
            ?: info?.meta?.songId?.takeIf { it.isNotBlank() }
            ?: info?.songmid?.takeIf { it.isNotBlank() }
            ?: song.sourceId?.takeIf { it.isNotBlank() }
            ?: song.id.removePrefix("wy_").takeIf { it.isNotBlank() }

    private fun resolveQqMid(song: MediaMetadata, info: LxMusicInfo?): String? =
        info?.mid?.takeIf { it.isNotBlank() }
            ?: info?.songmid?.takeIf { it.isNotBlank() }
            ?: info?.meta?.songId?.takeIf { it.isNotBlank() }
            ?: song.sourceId?.takeIf { it.isNotBlank() }
            ?: song.id.removePrefix("tx_").takeIf { it.isNotBlank() }

    private fun resolveKugouHash(song: MediaMetadata, info: LxMusicInfo?): String? =
        info?.hash?.takeIf { it.isNotBlank() }
            ?: info?.songmid?.takeIf { it.isNotBlank() }
            ?: info?.meta?.songId?.takeIf { it.isNotBlank() }
            ?: song.sourceId?.takeIf { it.isNotBlank() }
            ?: song.id.removePrefix("kg_").takeIf { it.isNotBlank() }

    private fun MediaMetadata.decodeMusicInfo(): LxMusicInfo? =
        sourceData?.let { runCatching { lxJson.decodeFromString<LxMusicInfo>(it) }.getOrNull() }

    private fun parseJsonObject(body: String): JsonObject? {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return null
        // QQ 音乐部分接口可能返回 callback(...) 包裹，这里顺便剥离 JSONP 外壳
        val jsonText = if (trimmed.startsWith("{")) {
            trimmed
        } else {
            val start = trimmed.indexOf('{')
            val end = trimmed.lastIndexOf('}')
            if (start >= 0 && end > start) trimmed.substring(start, end + 1) else return null
        }
        return runCatching { lxJson.parseToJsonElement(jsonText) as? JsonObject }.getOrNull()
    }

    private fun normalizeCoverUrl(url: String): String? {
        val normalized = url.trim()
            .replace(".kwcdn.kuwo.cn", ".kuwo.cn")
            .let { if (it.startsWith("//")) "https:$it" else it.replaceFirst("http://", "https://") }
        return normalized.takeIf { it.startsWith("https://") }
    }

    private val htmlEntityRegex = Regex("&(?:amp|lt|gt|quot|apos|nbsp|#\\d+|#x[0-9a-fA-F]+);")

    private fun decodeHtmlEntities(value: String): String {
        if ('&' !in value) return value
        return htmlEntityRegex.replace(value) { match ->
            when (val entity = match.value) {
                "&amp;" -> "&"
                "&lt;" -> "<"
                "&gt;" -> ">"
                "&quot;" -> "\""
                "&apos;" -> "'"
                "&nbsp;" -> " "
                else -> {
                    val code = if (entity.startsWith("&#x", ignoreCase = true)) {
                        entity.substring(3, entity.length - 1).toIntOrNull(16)
                    } else {
                        entity.substring(2, entity.length - 1).toIntOrNull()
                    }
                    code?.takeIf { Character.isValidCodePoint(it) && it !in 0xD800..0xDFFF }
                        ?.let { String(Character.toChars(it)) } ?: ""
                }
            }
        }
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.text(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    private fun JsonObject.long(vararg keys: String): Long? =
        keys.firstNotNullOfOrNull { (this[it] as? JsonPrimitive)?.longOrNull }
}
