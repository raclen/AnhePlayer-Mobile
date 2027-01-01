package com.dd3boh.outertune.source.lx

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.charset.StandardCharsets

/**
 * 洛雪音源在线导入：校验链接、下载脚本内容并解析显示名称。
 *
 * 允许指向无扩展名脚本端点的 http/https 链接，并拒绝常见 HTML 页面响应。
 */
object LxSourceInstaller {
    private const val MAX_SCRIPT_BYTES = 2L * 1024 * 1024
    private val httpClient = OkHttpClient()

    data class ImportedScript(
        val name: String,
        val script: String,
        val version: String? = null,
        val url: String? = null,
    )

    suspend fun download(url: String): Result<ImportedScript> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = validateDownloadUrl(url)

            val request = Request.Builder().url(trimmed).get().build()
            httpClient.newCall(request).execute().use { response ->
                check(response.isSuccessful) { "下载失败：HTTP ${response.code}" }
                val body = response.body
                val declaredLength = body.contentLength()
                check(declaredLength <= MAX_SCRIPT_BYTES) { "音源脚本超过大小限制" }
                val contentType = body.contentType()?.toString()
                val bytes = readBounded(body)
                val script = String(bytes, StandardCharsets.UTF_8)
                check(script.isNotBlank()) { "音源脚本内容为空" }
                check(!isHtmlResponse(contentType, script)) { "链接返回的是网页，不是音源脚本" }
                val meta = LxSourceNameResolver.parseMeta(script)
                val resolvedName = LxSourceNameResolver.resolve(script, trimmed)
                ImportedScript(
                    name = resolvedName,
                    script = script,
                    version = meta.version,
                    url = trimmed,
                )
            }
        }
    }

    internal fun validateDownloadUrl(raw: String): String {
        val trimmed = raw.trim()
        check(trimmed.isNotEmpty()) { "请输入音源脚本链接" }
        check(trimmed.none(Char::isWhitespace)) { "链接格式不正确" }
        val uri = runCatching { URI(trimmed) }.getOrElse { error("链接格式不正确") }
        val scheme = uri.scheme?.lowercase()
        check(scheme == "http" || scheme == "https") { "只支持 http/https 链接" }
        check(!uri.host.isNullOrBlank() && uri.userInfo.isNullOrEmpty()) { "链接格式不正确" }
        return trimmed
    }

    internal fun isHtmlResponse(contentType: String?, content: String): Boolean {
        val mediaType = contentType?.substringBefore(';')?.trim()?.lowercase()
        if (mediaType == "text/html" || mediaType == "application/xhtml+xml") return true

        val prefix = content.removePrefix("\uFEFF").trimStart().take(256).lowercase()
        return prefix.startsWith("<!doctype html") || prefix.startsWith("<html") ||
            prefix.startsWith("<head") || prefix.startsWith("<body")
    }

    private fun readBounded(body: ResponseBody): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        body.byteStream().use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                check(output.size().toLong() + count <= MAX_SCRIPT_BYTES) { "音源脚本超过大小限制" }
                output.write(buffer, 0, count)
            }
        }
        return output.toByteArray()
    }
}
